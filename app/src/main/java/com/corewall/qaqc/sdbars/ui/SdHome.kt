package com.corewall.qaqc.sdbars.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corewall.qaqc.sdbars.data.SdDrawingEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** اسم مشروع للوحات القديمة اللي مالهاش مشروع. */
const val NO_PROJECT = "General"

private fun projectOf(d: SdDrawingEntity) = d.project.ifBlank { NO_PROJECT }

/**
 * أول شاشة في SD Bars: المشاريع، وجوّه كل مشروع لوحاته — نفس فكرة
 * أقسام الحصر. اللوحة بتتفتح في مساحة الرسم.
 */
@Composable
fun SdProjectsHome(sd: SdBarsViewModel, onClose: () -> Unit) {
    val drawings by sd.drawings.collectAsStateWithLifecycle()
    var project by rememberSaveable { mutableStateOf<String?>(null) }
    var newProject by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = project != null) { project = null }

    val groups = remember(drawings) {
        drawings.groupBy(::projectOf).entries
            .sortedByDescending { e -> e.value.maxOf { it.updatedAt } }
    }
    val fmt = remember { SimpleDateFormat("d MMM yyyy", Locale.US) }

    Scaffold(
        containerColor = SdColors.page,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { val p = project; if (p == null) newProject = true else sd.newDrawingIn(if (p == NO_PROJECT) "" else p) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(if (project == null) "New project" else "New drawing") },
                containerColor = SdColors.accent, contentColor = Color.White
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // ── رأس
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (project != null) project = null else onClose() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = SdColors.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(project ?: "SD Bars", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SdColors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (project == null) "Reinforcement shop drawings · ${groups.size} project(s)"
                        else "${drawings.count { projectOf(it) == project }} drawing(s)",
                        fontSize = 12.sp, color = SdColors.textMuted
                    )
                }
            }
            HorizontalDivider(color = SdColors.outline)

            val p = project
            if (p == null) {
                if (groups.isEmpty()) EmptyState(
                    "No projects yet",
                    "Create a project, then add shop drawings to it. Each drawing has its own bars and BBS."
                ) else LazyColumn(
                    contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(groups, key = { it.key }) { g ->
                        val latest = g.value.maxOf { it.updatedAt }
                        Card(
                            title = g.key,
                            subtitle = "${g.value.size} drawing(s) · updated ${fmt.format(Date(latest))}",
                            leading = { IconBadge(Icons.Filled.FolderOpen) },
                            onClick = { project = g.key },
                            menu = listOf(
                                "Rename" to { renaming = g.key },
                                "Delete" to { deleting = g.key }
                            )
                        )
                    }
                }
            } else {
                val list = drawings.filter { projectOf(it) == p }.sortedBy { it.number }
                if (list.isEmpty()) EmptyState("No drawings", "Add the first shop drawing to this project.")
                else LazyColumn(
                    contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(list, key = { it.id }) { d ->
                        Card(
                            title = "${d.number}  ·  Rev ${d.revision}",
                            subtitle = listOf(d.title, d.element, d.floor).filter { it.isNotBlank() }.joinToString(" · ")
                                .ifBlank { "Updated ${fmt.format(Date(d.updatedAt))}" },
                            leading = { IconBadge(Icons.Filled.Architecture) },
                            onClick = { sd.openDrawing(d.id) },
                            menu = listOf(
                                "Duplicate" to { sd.duplicateDrawing(d.id) },
                                "Delete" to { sd.deleteDrawing(d.id) }
                            )
                        )
                    }
                }
            }
        }
    }

    if (newProject) NameDialog("New project", "", "Create", { newProject = false }) { n ->
        newProject = false; sd.createProject(n)
    }
    renaming?.let { old ->
        NameDialog("Rename project", old, "Rename", { renaming = null }) { n ->
            renaming = null
            sd.renameProject(if (old == NO_PROJECT) "" else old, n)
            if (project == old) project = n
        }
    }
    deleting?.let { name ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"$name\"?") },
            text = { Text("All drawings in this project and their revisions will be deleted. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    sd.deleteProject(if (name == NO_PROJECT) "" else name); deleting = null
                    if (project == name) project = null
                }) { Text("Delete", color = SdColors.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Card(
    title: String,
    subtitle: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    menu: List<Pair<String, () -> Unit>>
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)
            .border(1.dp, SdColors.outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = SdColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 12.sp, color = SdColors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More", tint = SdColors.textMuted) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                menu.forEach { (label, action) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
                }
            }
        }
    }
}

@Composable
private fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(SdColors.accentSoft),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = SdColors.accent) }
}

@Composable
private fun EmptyState(title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(SdColors.accentSoft),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Architecture, null, tint = SdColors.accent, modifier = Modifier.size(36.dp)) }
        Spacer(Modifier.height(16.dp))
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = SdColors.text)
        Spacer(Modifier.height(6.dp))
        Text(body, fontSize = 14.sp, color = SdColors.textMuted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onOk(text.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
