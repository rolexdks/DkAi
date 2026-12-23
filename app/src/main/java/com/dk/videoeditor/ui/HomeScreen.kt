package com.dk.videoeditor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.data.ProjectSummary
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.ui.theme.DkColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(vm: EditorViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.refreshProjects() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) {
            list.forEach { persist(ctx, it) }
            vm.newProject()
            vm.addMainMedia(list)
        }
    }
    var confirmDelete by remember { mutableStateOf<ProjectSummary?>(null) }

    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(16.dp))
        Text("DK Video Editor", color = DkColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Offline · Free · No watermark", color = DkColors.TextDim, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(18.dp)).background(DkColors.Yellow)
                .clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Add, null, tint = Color.Black, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("New project", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("Pick videos & photos from your phone", color = Color.Black.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = { vm.newProject() }) { Text("Start with an empty project", color = DkColors.TextDim) }
        Spacer(Modifier.height(8.dp))
        if (vm.projects.isNotEmpty()) {
            Text("Projects (auto-saved)", color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.projects, key = { it.id }) { s ->
                ProjectRow(vm, s, first = s == vm.projects.first(), onDelete = { confirmDelete = s })
            }
            if (vm.projects.isEmpty()) item {
                Text("Your projects are saved automatically on this phone and you can continue editing any time.", color = DkColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 30.dp))
            }
        }
    }
    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete project?") },
            text = { Text("\"${s.title}\" will be removed from this phone. Your original videos are not deleted.") },
            confirmButton = { TextButton(onClick = { vm.deleteProject(s.id); confirmDelete = null }) { Text("Delete", color = DkColors.Danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
            containerColor = DkColors.Panel,
        )
    }
}

@Composable
private fun ProjectRow(vm: EditorViewModel, s: ProjectSummary, first: Boolean, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val thumb by produceState<ImageBitmap?>(null, s.thumbUri) {
        value = s.thumbUri?.let { vm.thumbs.get(it, 0, 160)?.asImageBitmap() }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DkColors.Panel).clickable { vm.openProject(s.id) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 56.dp, height = 72.dp).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
            val b = thumb
            if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Default.Movie, null, tint = DkColors.TextDim)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = DkColors.Text, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("${formatTime(s.durationMs)} · ${s.clipCount} clips", color = DkColors.TextDim, fontSize = 12.sp)
            Text("Edited " + SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(s.updatedAt)), color = DkColors.TextDim, fontSize = 12.sp)
            if (first) Text("Continue editing", color = DkColors.Yellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = DkColors.Text) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; vm.openProject(s.id) })
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; vm.duplicateProject(s.id) })
                DropdownMenuItem(text = { Text("Delete", color = DkColors.Danger) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
