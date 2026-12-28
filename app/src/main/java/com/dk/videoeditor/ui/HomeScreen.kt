package com.dk.videoeditor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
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
fun HomeScreen(vm: EditorViewModel, tvm: com.dk.videoeditor.thumb.ThumbViewModel, onSettings: () -> Unit = {}) {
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
    var section by rememberSaveable { mutableIntStateOf(0) }
    // Thumbnail Designer: opens the gallery straight away; the picked photo becomes the design
    val pickThumbPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { persist(ctx, uri); tvm.newDesign(uri.toString()) }
    }
    LaunchedEffect(Unit) { tvm.refresh() }

    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // new 3D DK logo
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.dk.videoeditor.R.drawable.ic_launcher_bg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.dk.videoeditor.R.drawable.ic_launcher_fg), "DK", Modifier.fillMaxSize().graphicsLayer { scaleX = 1.45f; scaleY = 1.45f })
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("DK Video Editor", color = DkColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Offline · Free · No watermark", color = DkColors.TextDim, fontSize = 13.sp)
            }
            val hasUpdate = com.dk.videoeditor.update.AppUpdater.state is com.dk.videoeditor.update.UpdateState.Available
            // DK Video Downloader (triangle icon)
            IconButton(onClick = { DownloaderNav.open = true }) { com.dk.videoeditor.downloader.DkDownloaderIcon(Modifier.size(28.dp)) }
            Box {
                IconButton(onClick = onSettings) { Icon(androidx.compose.material.icons.Icons.Default.Settings, "Settings", tint = DkColors.Text, modifier = Modifier.size(28.dp)) }
                if (hasUpdate) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(DkColors.Yellow))
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().height(146.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(DkColors.Yellow)
                    .clickable { section = 0; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }.padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Icon(Icons.Default.Movie, null, tint = Color.Black, modifier = Modifier.size(32.dp))
                Column {
                    Text("Video Editor", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Pick videos & photos", color = Color.Black.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(DkColors.Panel)
                    .border(2.dp, DkColors.Yellow, RoundedCornerShape(18.dp))
                    .clickable { section = 1; pickThumbPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Icon(Icons.Default.Image, null, tint = DkColors.Yellow, modifier = Modifier.size(32.dp))
                Column {
                    Text("Thumbnail Designer", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 19.sp)
                    Text("Pick a photo from gallery", color = DkColors.TextDim, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        // DK Voice Studio (record + clean voice, offline)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DkColors.Panel)
                .border(1.dp, DkColors.Panel3, RoundedCornerShape(16.dp))
                .clickable { com.dk.videoeditor.voice.VoiceNav.open = true }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFFF3B30)), contentAlignment = Alignment.Center) {
                Icon(androidx.compose.material.icons.Icons.Default.Mic, null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("DK Voice Studio", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("आवाज़ रिकॉर्ड करें, फ़ाइल से आवाज़ लाएँ, WAV / MP3 / M4A में निकालें", color = DkColors.TextDim, fontSize = 12.sp, lineHeight = 15.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (section == 0) TextButton(onClick = { vm.newProject() }) { Text("Empty video project", color = DkColors.TextDim) }
            else TextButton(onClick = { tvm.newDesign() }) { Text("Blank thumbnail canvas", color = DkColors.TextDim) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Videos (${vm.projects.size})", section == 0) { section = 0 }
            Chip("Thumbnails (${tvm.saved.size})", section == 1) { section = 1 }
        }
        if (section == 0) LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.projects, key = { it.id }) { s ->
                ProjectRow(vm, s, first = s == vm.projects.first(), onDelete = { confirmDelete = s })
            }
            if (vm.projects.isEmpty()) item {
                Text("Your projects are saved automatically on this phone and you can continue editing any time.", color = DkColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 30.dp))
            }
        } else androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            androidx.compose.foundation.lazy.grid.GridCells.Fixed(2), Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(tvm.saved.size, key = { tvm.saved[it].id }) { i -> ThumbCard(tvm, tvm.saved[i]) }
            if (tvm.saved.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                Text("Tap Thumbnail Designer, pick a photo and design YouTube thumbnails with text, filters, cartoon / oil-paint looks, PNGs and shapes. Designs are saved automatically.", color = DkColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 24.dp))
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
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        var name by remember(s.id) { mutableStateOf(s.title) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename project") },
            text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text("Name") }) },
            confirmButton = { TextButton(onClick = { vm.renameProject(s.id, name); renaming = false }) { Text("Save", color = DkColors.Yellow) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
            containerColor = DkColors.Panel,
        )
    }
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
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; vm.duplicateProject(s.id) })
                DropdownMenuItem(text = { Text("Delete", color = DkColors.Danger) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun ThumbCard(tvm: com.dk.videoeditor.thumb.ThumbViewModel, s: com.dk.videoeditor.thumb.ThumbSummary) {
    var menu by remember { mutableStateOf(false) }
    val img by produceState<ImageBitmap?>(null, s.preview, s.updatedAt) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { s.preview?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() } }
    }
    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(DkColors.Panel).clickable { tvm.openDesign(s.id) }.padding(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
            val b = img
            if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else Icon(Icons.Default.Image, null, tint = DkColors.TextDim)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.title, color = DkColors.Text, fontSize = 13.sp, maxLines = 1)
                Text(s.size.label, color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1)
            }
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Default.MoreVert, "More", tint = DkColors.Text) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; tvm.openDesign(s.id) })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; tvm.duplicateDesign(s.id) })
                    DropdownMenuItem(text = { Text("Delete", color = DkColors.Danger) }, onClick = { menu = false; tvm.deleteDesign(s.id) })
                }
            }
        }
    }
}
