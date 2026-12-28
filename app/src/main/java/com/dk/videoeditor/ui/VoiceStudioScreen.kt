package com.dk.videoeditor.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.voice.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RecRed = Color(0xFFFF3B30)
private val MeterGreen = Color(0xFF30D158)
private val MeterYellow = Color(0xFFFFD60A)

/** DK Voice Studio: a section inside DK Video Editor (all screens in Hindi). */
@Composable
fun VoiceStudioScreen(vm: VoiceStudioViewModel, onBack: () -> Unit) {
    val p = vm.project
    if (p == null) VoiceProjectList(vm, onBack) else VoiceProjectScreen(vm, p)
    vm.busy?.let { BusyDialog(it) { vm.cancelBusy() } }
    // short message bar
    vm.toast?.let { msg ->
        LaunchedEffect(msg) { delay(4500); if (vm.toast == msg) vm.toast = null }
    }
}

@Composable
private fun ToastBar(vm: VoiceStudioViewModel) {
    val msg = vm.toast ?: return
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel3).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(msg, color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (msg.startsWith("सहेजा गया") && vm.lastExport != null) TextButton(onClick = { vm.shareIntent()?.let { runCatching { ctx.startActivity(it) } } }) {
            Text("शेयर करें", color = DkColors.Yellow, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ============================================================================ project list
@Composable
private fun VoiceProjectList(vm: VoiceStudioViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { vm.refresh() }
    var del by remember { mutableStateOf<VoiceProject?>(null) }
    var licenses by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "वापस", tint = DkColors.Text) }
            Column(Modifier.weight(1f)) {
                Text("DK Voice Studio", color = DkColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("आवाज़ रिकॉर्ड करें · सब फ़ोन पर, बिना इंटरनेट", color = DkColors.TextDim, fontSize = 12.sp)
            }
            IconButton(onClick = { licenses = true }) { Icon(Icons.Default.Info, "लाइसेंस", tint = DkColors.TextDim) }
        }
        PrimaryButton("नया आवाज़ प्रोजेक्ट", Modifier.padding(horizontal = 16.dp)) { vm.newProject() }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.projects, key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DkColors.Panel).clickable { vm.open(p.id) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Mic, null, tint = DkColors.Yellow)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = DkColors.Text, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        val parts = p.sources.count { s -> p.clips.any { it.sourceId == s.id } }
                        Text("${formatTime(p.durationMs)} · $parts हिस्से", color = DkColors.TextDim, fontSize = 12.sp)
                        Text("बदला: " + SimpleDateFormat("d MMM, HH:mm", Locale("hi", "IN")).format(Date(p.updatedAt)), color = DkColors.TextDim, fontSize = 12.sp)
                    }
                    IconButton(onClick = { del = p }) { Icon(Icons.Default.Delete, "हटाएँ", tint = DkColors.TextDim) }
                }
            }
            if (vm.projects.isEmpty()) item {
                Text(
                    "\"नया आवाज़ प्रोजेक्ट\" दबाएँ। रिकॉर्डिंग 48 kHz पर होती है और हर बदलाव अपने आप सहेजा जाता है। आपकी मूल रिकॉर्डिंग कभी नहीं बदलती।",
                    color = DkColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
        ToastBar(vm)
    }
    del?.let { p ->
        AlertDialog(
            onDismissRequest = { del = null }, containerColor = DkColors.Panel,
            title = { Text("प्रोजेक्ट हटाएँ?", color = DkColors.Text) },
            text = { Text("\"${p.name}\" और उसकी सारी रिकॉर्डिंग इस फ़ोन से हट जाएँगी। जो फ़ाइलें आप पहले निकाल चुके हैं (Music/DK Voice) वे नहीं हटेंगी।", color = DkColors.TextDim) },
            confirmButton = { TextButton(onClick = { vm.deleteProject(p.id); del = null }) { Text("हटाएँ", color = DkColors.Danger) } },
            dismissButton = { TextButton(onClick = { del = null }) { Text("रहने दें", color = DkColors.TextDim) } },
        )
    }
    if (licenses) LicenseDialog { licenses = false }
}

@Composable
private fun LicenseDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember {
        runCatching { ctx.assets.open("voice_licenses.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    AlertDialog(
        onDismissRequest = onClose, containerColor = DkColors.Panel,
        title = { Text("इस्तेमाल हुए पैकेज और लाइसेंस", color = DkColors.Text) },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { Text(text, color = DkColors.TextDim, fontSize = 12.sp) } },
        confirmButton = { TextButton(onClick = onClose) { Text("ठीक है", color = DkColors.Yellow) } },
    )
}

// ============================================================================ project
@Composable
private fun VoiceProjectScreen(vm: VoiceStudioViewModel, p: VoiceProject) {
    val rec = vm.recorder ?: return
    val state by rec.state.collectAsState()
    val playing by vm.player.playing.collectAsState()
    val pos by vm.player.pos.collectAsState()
    var rename by remember { mutableStateOf(false) }
    var exportSheet by remember { mutableStateOf(false) }
    var removePart by remember { mutableStateOf<VoiceSource?>(null) }
    BackHandler { vm.closeProject() }
    // the screen stays on while recording
    val view = LocalView.current
    DisposableEffect(state) {
        view.keepScreenOn = state != RecState.IDLE
        onDispose { view.keepScreenOn = false }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importAudio(uri) }

    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.closeProject() }) { Icon(Icons.Default.ArrowBack, "वापस", tint = DkColors.Text) }
            Column(Modifier.weight(1f).clickable(enabled = state == RecState.IDLE) { rename = true }) {
                Text(p.name, color = DkColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("कुल ${formatTime(p.durationMs)} · अपने आप सहेजा जाता है", color = DkColors.TextDim, fontSize = 12.sp)
            }
            if (state == RecState.IDLE) IconButton(onClick = { rename = true }) { Icon(Icons.Default.Edit, "नाम बदलें", tint = DkColors.TextDim) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            RecordPanel(vm, rec, state)
            Spacer(Modifier.height(14.dp))
            if (state == RecState.IDLE && p.durationFrames > 0) {
                VoiceEditorPanel(vm, p, enabled = vm.busy == null)
                Spacer(Modifier.height(14.dp))
            }
            val parts = p.sources.filter { s -> p.clips.any { it.sourceId == s.id } }
            if (parts.isNotEmpty()) {
                Text("आवाज़ के हिस्से (क्रम से)", color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                parts.forEach { s -> PartRow(vm, p, s, enabled = state == RecState.IDLE, onRemove = { removePart = s }) }
            } else if (state == RecState.IDLE) {
                Text("अभी कोई आवाज़ नहीं है। ऊपर रिकॉर्ड करें या किसी ऑडियो / वीडियो फ़ाइल से आवाज़ लाएँ।", color = DkColors.TextDim, fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
        if (state == RecState.IDLE) {
            if (playing && p.durationFrames > 0) LinearProgressIndicator(
                progress = { (pos.toFloat() / p.durationFrames).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp), color = DkColors.Yellow, trackColor = DkColors.Panel3,
            )
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BarButton(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, if (playing) "रोकें" else "सब सुनें", Modifier.weight(1f), enabled = p.durationFrames > 0) {
                    if (playing) vm.stopPlay() else vm.play()
                }
                BarButton(Icons.Default.FileOpen, "फ़ाइल लाएँ", Modifier.weight(1f)) { runCatching { importer.launch(arrayOf("audio/*", "video/*")) } }
                BarButton(Icons.Default.IosShare, "निकालें", Modifier.weight(1f), enabled = p.durationFrames > 0, highlight = true) { exportSheet = true }
            }
        }
        ToastBar(vm)
    }

    if (rename) {
        var t by remember { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { rename = false }, containerColor = DkColors.Panel,
            title = { Text("नाम बदलें", color = DkColors.Text) },
            text = { OutlinedTextField(t, { t = it.take(60) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(t); rename = false }) { Text("सहेजें", color = DkColors.Yellow) } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("रहने दें", color = DkColors.TextDim) } },
        )
    }
    removePart?.let { s ->
        AlertDialog(
            onDismissRequest = { removePart = null }, containerColor = DkColors.Panel,
            title = { Text("यह हिस्सा हटाएँ?", color = DkColors.Text) },
            text = { Text("\"${s.label}\" आवाज़ की पटरी से हट जाएगा।", color = DkColors.TextDim) },
            confirmButton = { TextButton(onClick = { vm.removeSource(s.id); removePart = null }) { Text("हटाएँ", color = DkColors.Danger) } },
            dismissButton = { TextButton(onClick = { removePart = null }) { Text("रहने दें", color = DkColors.TextDim) } },
        )
    }
    if (exportSheet) ExportDialog(onPick = { exportSheet = false; vm.export(it) }, onClose = { exportSheet = false })
}

@Composable
private fun BarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, enabled: Boolean = true, highlight: Boolean = false, onClick: () -> Unit) {
    val bg = if (highlight && enabled) DkColors.Yellow else DkColors.Panel2
    val fg = when { !enabled -> DkColors.TextDim.copy(alpha = 0.5f); highlight -> Color.Black; else -> DkColors.Text }
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(bg).clickable(enabled = enabled, onClick = onClick).padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ============================================================================ recording
@Composable
private fun RecordPanel(vm: VoiceStudioViewModel, rec: StudioRecorder, state: RecState) {
    val ctx = LocalContext.current
    val level by rec.level.collectAsState()
    val kept by rec.kept.collectAsState()
    val roomLeft by rec.roomLeftMs.collectAsState()
    val noise by rec.noiseDb.collectAsState()
    val tick by rec.peakTick.collectAsState()
    val error by rec.error.collectAsState()
    val inputs = remember(state) { if (state == RecState.IDLE) rec.inputs() else emptyList() }
    var micId by rememberSaveableInt(0)
    var confirmDiscard by remember { mutableStateOf(false) }
    var pendingStart by remember { mutableStateOf(false) }
    val mic = inputs.firstOrNull { it.id == micId } ?: inputs.firstOrNull() ?: MicInput(0, "अपने आप", MicInput.Kind.AUTO)
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true) { if (pendingStart) vm.startRecording(mic) }
        else vm.toast = "माइक की अनुमति नहीं मिली। सेटिंग में जाकर DK को माइक की अनुमति दें।"
        pendingStart = false
    }
    fun start() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startRecording(mic)
        else {
            pendingStart = true
            perm.launch(buildList { add(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }.toTypedArray())
        }
    }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DkColors.Panel).padding(14.dp)) {
        when (state) {
            RecState.IDLE -> {
                Text("माइक चुनें", color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                ChipRow { inputs.forEach { m -> Chip(m.name, m.id == mic.id) { micId = m.id } } }
                Text("तार वाला या USB माइक लगाने पर वह यहाँ अपने आप दिखेगा।", color = DkColors.TextDim, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(RecRed).clickable { start() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Mic, "रिकॉर्ड शुरू करें", tint = Color.White, modifier = Modifier.size(32.dp)) }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("रिकॉर्ड शुरू करें", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("पहले 3 सेकंड चुप रहें, कमरे का शोर नापा जाएगा", color = DkColors.TextDim, fontSize = 12.sp)
                    }
                }
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = DkColors.Danger, fontSize = 13.sp) }
            }
            RecState.ROOM_TONE -> {
                Text("चुप रहें… कमरे का शोर नाप रहे हैं", color = DkColors.Yellow, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${((roomLeft + 999) / 1000).coerceAtLeast(1)} सेकंड", color = DkColors.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LevelBar(level)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { vm.discardRecording() }) { Text("रद्द करें", color = DkColors.TextDim) }
            }
            RecState.RECORDING, RecState.PAUSED, RecState.SAVING -> {
                val paused = state == RecState.PAUSED
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(if (paused) DkColors.TextDim else RecRed))
                    Spacer(Modifier.width(8.dp))
                    Text(if (paused) "रुका हुआ" else if (state == RecState.SAVING) "सहेज रहे हैं…" else "रिकॉर्डिंग चालू", color = DkColors.Text, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(VoiceFormat.framesToMs(kept)), color = DkColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                noise?.let { Text("कमरा: ${RoomNoise.verdict(it)} (${it.toInt()} dB)", color = DkColors.TextDim, fontSize = 12.sp) }
                Spacer(Modifier.height(8.dp))
                LiveWave(rec, tick)
                Spacer(Modifier.height(8.dp))
                LevelBar(level)
                if (level.tooLoud) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "बहुत तेज़ है, आवाज़ फट सकती है। माइक थोड़ा दूर रखें या धीरे बोलें।",
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(RecRed).padding(8.dp),
                    )
                }
                Text(rec.formatLabel, color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(10.dp))
                if (paused) {
                    Text("गलत बोला? पीछे जाएँ और वहीं से फिर बोलें, पीछे का हिस्सा हट जाएगा।", color = DkColors.TextDim, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallBtn("पीछे 5 सेकंड", Modifier.weight(1f), enabled = kept > 0) { rec.rewind(5000) }
                        SmallBtn("पीछे 10 सेकंड", Modifier.weight(1f), enabled = kept > 0) { rec.rewind(10000) }
                        SmallBtn("सुनें", Modifier.weight(1f), enabled = kept > 0) { vm.playTake() }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.stopPlay(); if (paused) rec.resume() else rec.pause() }, enabled = state != RecState.SAVING,
                        modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (paused) RecRed else DkColors.Panel3, contentColor = Color.White),
                    ) { Icon(if (paused) Icons.Default.Mic else Icons.Default.Pause, null); Spacer(Modifier.width(6.dp)); Text(if (paused) "फिर बोलें" else "रोकें") }
                    Button(
                        onClick = { vm.stopPlay(); vm.stopRecording() }, enabled = state != RecState.SAVING,
                        modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DkColors.Text, contentColor = Color.Black),
                    ) { Icon(Icons.Default.Check, null); Spacer(Modifier.width(6.dp)); Text("पूरा करें", fontWeight = FontWeight.SemiBold) }
                }
                TextButton(onClick = { confirmDiscard = true }, enabled = state != RecState.SAVING) { Text("यह रिकॉर्डिंग हटाएँ", color = DkColors.TextDim) }
            }
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false }, containerColor = DkColors.Panel,
        title = { Text("रिकॉर्डिंग हटाएँ?", color = DkColors.Text) },
        text = { Text("अभी की पूरी रिकॉर्डिंग हट जाएगी।", color = DkColors.TextDim) },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.stopPlay(); vm.discardRecording() }) { Text("हटाएँ", color = DkColors.Danger) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("रहने दें", color = DkColors.TextDim) } },
    )
}

@Composable
private fun rememberSaveableInt(v: Int) = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(v) }

@Composable
private fun SmallBtn(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (enabled) DkColors.Text else DkColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
}

/** Meter: -60..0 dBFS. RMS bar, peak tick and peak-hold line; red above -6 dB. */
@Composable
private fun LevelBar(l: Level) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(4.dp)).background(DkColors.Panel3)) {
            fun x(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f) * size.width
            val rx = x(l.rmsDb)
            val col = when { l.peakDb >= -1f -> RecRed; l.peakDb >= -6f -> MeterYellow; else -> MeterGreen }
            drawRect(col.copy(alpha = 0.55f), size = Size(x(l.peakDb), size.height))
            drawRect(col, size = Size(rx, size.height))
            val hx = x(l.holdDb)
            drawRect(Color.White, topLeft = Offset((hx - 2f).coerceAtLeast(0f), 0f), size = Size(3f, size.height))
            // -6 and -1 dB marks
            drawRect(Color(0x66FFFFFF), topLeft = Offset(x(-6f), 0f), size = Size(1.5f, size.height))
            drawRect(Color(0x99FF3B30), topLeft = Offset(x(-1f), 0f), size = Size(1.5f, size.height))
        }
        Row(Modifier.fillMaxWidth()) {
            Text("-60", color = DkColors.TextDim, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text("ऊँचाई ${l.holdDb.coerceAtLeast(-60f).toInt()} dB" + if (l.clips > 0) " · फटी ${l.clips} बार" else "", color = if (l.clips > 0) RecRed else DkColors.TextDim, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text("0 dB", color = DkColors.TextDim, fontSize = 10.sp)
        }
    }
}

/** Live waveform of the kept voice (last ~6 s, newest on the right). */
@Composable
private fun LiveWave(rec: StudioRecorder, tick: Int) {
    Canvas(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B0B0D))) {
        val n = rec.peakCount.coerceAtMost(tick.coerceAtLeast(0))
        val arr = rec.peaks
        val bar = 3f
        val cols = (size.width / bar).toInt().coerceAtLeast(1)
        val per = 2 // 20 ms per column -> 6 s on a normal phone
        val mid = size.height / 2
        val lastCol = n / per
        val first = (lastCol - cols).coerceAtLeast(0)
        for (c in first until lastCol) {
            var m = 0f
            val s = c * per
            for (k in s until minOf(s + per, n, arr.size)) if (arr[k] > m) m = arr[k]
            val h = (m.coerceIn(0f, 1f) * mid).coerceAtLeast(1f)
            val x = (c - first) * bar
            drawRect(if (m >= 0.9f) RecRed else DkColors.Yellow, topLeft = Offset(x, mid - h), size = Size(bar - 1f, h * 2))
        }
    }
}

// ============================================================================ parts
@Composable
private fun PartRow(vm: VoiceStudioViewModel, p: VoiceProject, s: VoiceSource, enabled: Boolean, onRemove: () -> Unit) {
    val len = p.clips.filter { it.sourceId == s.id }.sumOf { it.lengthFrames }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { vm.playSource(s.id) }, enabled = enabled, modifier = Modifier.size(40.dp).clip(CircleShape).background(DkColors.Panel3)) {
            Icon(Icons.Default.PlayArrow, "सुनें", tint = DkColors.Text)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (s.kind == SourceKind.RECORDING) Icons.Default.Mic else Icons.Default.AudioFile, null, tint = DkColors.TextDim, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.label, color = DkColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                Text(formatTime(VoiceFormat.framesToMs(len)), color = DkColors.TextDim, fontSize = 12.sp)
            }
            val pk = vm.peaks[s.id]
            if (pk != null) MiniWave(pk, Modifier.fillMaxWidth().height(28.dp).padding(vertical = 3.dp))
            val info = buildList {
                s.mic?.takeIf { it.isNotBlank() }?.let { add(it) }
                s.noiseFloorDb?.let { add("कमरा: " + RoomNoise.verdict(it)) }
                if (s.clipped > 0) add("कुछ जगह आवाज़ फटी")
            }.joinToString(" · ")
            if (info.isNotEmpty()) Text(info, color = if (s.clipped > 0) RecRed else DkColors.TextDim, fontSize = 11.sp, maxLines = 2)
        }
        IconButton(onClick = onRemove, enabled = enabled) { Icon(Icons.Default.Close, "हटाएँ", tint = DkColors.TextDim) }
    }
}

@Composable
private fun MiniWave(peaks: FloatArray, modifier: Modifier) {
    Canvas(modifier) {
        if (peaks.isEmpty()) return@Canvas
        val cols = (size.width / 2f).toInt().coerceAtLeast(1)
        val mid = size.height / 2
        for (c in 0 until cols) {
            val a = (c.toLong() * peaks.size / cols).toInt()
            val b = (((c + 1).toLong() * peaks.size / cols).toInt()).coerceAtLeast(a + 1).coerceAtMost(peaks.size)
            var m = 0f
            for (k in a until b) if (peaks[k] > m) m = peaks[k]
            val h = (m.coerceIn(0f, 1f) * mid).coerceAtLeast(0.5f)
            drawRect(DkColors.TextDim, topLeft = Offset(c * 2f, mid - h), size = Size(1.4f, h * 2))
        }
    }
}

// ============================================================================ export / busy
@Composable
private fun ExportDialog(onPick: (ExportFormat) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, containerColor = DkColors.Panel,
        title = { Text("आवाज़ निकालें", color = DkColors.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("फ़ाइल Music/DK Voice में सहेजी जाएगी।", color = DkColors.TextDim, fontSize = 12.sp)
                ExportFormat.values().forEach { f ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, DkColors.Panel3, RoundedCornerShape(12.dp)).clickable { onPick(f) }.padding(12.dp),
                    ) {
                        Text(f.label, color = DkColors.Text, fontWeight = FontWeight.Bold)
                        Text(f.detail, color = DkColors.TextDim, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("रहने दें", color = DkColors.TextDim) } },
    )
}

@Composable
private fun BusyDialog(b: VoiceBusy, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {}, containerColor = DkColors.Panel,
        title = { Text(b.label, color = DkColors.Text) },
        text = {
            Column {
                LinearProgressIndicator(progress = { b.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                Spacer(Modifier.height(6.dp))
                Text("${(b.progress * 100).toInt()}%", color = DkColors.TextDim, fontSize = 12.sp)
            }
        },
        confirmButton = { if (b.job != null) TextButton(onClick = onCancel) { Text("रोकें", color = DkColors.Danger) } },
    )
}
