package com.dk.videoeditor.ui.sheets

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.audio.SfxLibrary
import com.dk.videoeditor.engine.audio.VoiceRecorder
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun BigOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(14.dp)).background(DkColors.Panel2).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = DkColors.Yellow, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = DkColors.Text, fontWeight = FontWeight.SemiBold)
            Text(sub, color = DkColors.TextDim, fontSize = 12.sp)
        }
    }
}

/** Local-only audio sources (no online search, no trending feeds). */
@Composable
fun AudioAddPanel(pickers: Pickers, onDone: () -> Unit) {
    ToolPanel("Add audio", onDone) {
        BigOption(Icons.Default.FolderOpen, "Import from files", "Music or any audio file on this phone") { pickers.audio(); onDone() }
        BigOption(Icons.Default.VideoFile, "Extract from video", "Use the sound of any video on this phone") { pickers.videoForAudio(); onDone() }
    }
}

@Composable
fun AudioEditPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val a = vm.selectedAudio() ?: run { onDone(); return }
    var tab by remember { mutableIntStateOf(2) }
    var source by remember(a.id) { mutableStateOf(if (vm.project.audio.any { it.isVoiceover && it.id != a.id }) DuckSource.VOICEOVER else a.duckSource) }
    var level by remember(a.id) { mutableFloatStateOf(a.duckLevel * 100f) }
    var gapLevel by remember(a.id) { mutableFloatStateOf(a.duckGapLevel * 100f) }
    ToolPanel("Audio", onDone) {
        ChipRow { listOf("Auto", "Volume", "Ducking", "Fade").forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
        when (tab) {
            0 -> {
                Text("One-tap tools that analyse this track on the phone.", color = DkColors.TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                BigOption(Icons.Default.GraphicEq, "Detect beats", if (a.beats.isEmpty()) "Mark the beats on the track" else "${a.beats.size} beats marked") { vm.detectBeats() }
                BigOption(Icons.Default.VolumeDown, "Auto duck", "Lower the music while someone talks") { vm.applyDucking(source, level / 100f, maxOf(level, gapLevel) / 100f) }
            }
            1 -> {
                DkSlider("Volume", a.volume * 100f, 0f..200f, format = { "${it.toInt()}%" },
                    onChange = { vm.updateAudio(a.id, true) { x -> x.copy(volume = it / 100f) } }, onEnd = { vm.endLive() })
                ToggleRow("Voice enhance", a.voiceEnhance) { vm.updateAudio(a.id) { x -> x.copy(voiceEnhance = it) } }
            }
            2 -> {
                if (a.gainKeys.isNotEmpty()) ToggleRow("Ducking", a.duckOn) { on -> vm.updateAudio(a.id) { x -> x.copy(duckOn = on) } }
                val t by vm.preview.position.collectAsState()
                val g = vm.duckGainAt(a, t)
                Text(
                    when { a.gainKeys.isEmpty() -> "Ducking is off. Tap Apply to analyse speech."; !a.duckOn -> "Ducking is OFF (speech parts are kept, turn on anytime)."; g != null -> "Ducking now: music at ${(g * 100).toInt()}%"; else -> "Ducking ON - no speech at the playhead" },
                    color = if (g != null) DkColors.Yellow else DkColors.TextDim, fontSize = 12.sp,
                )
                Text("Detect", color = DkColors.TextDim, fontSize = 12.sp)
                ChipRow { DuckSource.entries.forEach { s -> Chip(s.label, source == s) { source = s } } }
                val live = a.duckSpeech.isNotEmpty()
                DkSlider("Music volume when someone's talking", level, 0f..100f, format = { "${it.toInt()}%" },
                    onChange = { level = it; if (gapLevel < it) gapLevel = it; if (live) vm.retuneDucking(level / 100f, maxOf(level, gapLevel) / 100f, liveOnly = true) },
                    onEnd = { if (live) vm.endLive() })
                DkSlider("Music volume between dialogue", maxOf(level, gapLevel), 0f..100f, format = { "${it.toInt()}%" },
                    onChange = { gapLevel = maxOf(level, it); if (live) vm.retuneDucking(level / 100f, gapLevel / 100f, liveOnly = true) },
                    onEnd = { if (live) vm.endLive() })
                Text("Speed (how fast the music goes down and comes back)", color = DkColors.TextDim, fontSize = 12.sp)
                ChipRow {
                    com.dk.videoeditor.model.DuckSpeed.entries.forEach { s ->
                        Chip(s.label, a.duckSpeed == s) { vm.retuneDucking(level / 100f, maxOf(level, gapLevel) / 100f, speed = s) }
                    }
                }
                val sp = a.duckSpeed
                Text(
                    (if (live) "Changes apply instantly - play the video to hear it. " else "") +
                        "Music goes down ${sp.attackMs} ms before speech and comes back in ${sp.releaseMs} ms. Pauses under ${"%.1f".format(sp.holdMs / 1000f)} s stay at the talking level. " +
                        "Loud and quiet parts of the music are evened out (max ±4 dB) so the voice stays on top.",
                    color = DkColors.TextDim, fontSize = 11.sp,
                )
                Spacer(Modifier.height(6.dp))
                Row {
                    PrimaryButton(if (a.duckSpeech.isNotEmpty()) "Detect speech again" else "Apply ducking", Modifier.weight(1f)) { vm.applyDucking(source, level / 100f, maxOf(level, gapLevel) / 100f) }
                    if (a.gainKeys.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.clearDucking() }, modifier = Modifier.height(46.dp), shape = RoundedCornerShape(12.dp)) { Text("Remove", color = DkColors.Text) }
                    }
                }
            }
            3 -> {
                val maxFade = (a.durationMs / 2f / 1000f).coerceAtLeast(0.1f).coerceAtMost(10f)
                DkSlider("Fade in", a.fadeInMs / 1000f, 0f..maxFade, format = { "%.1fs".format(it) },
                    onChange = { vm.updateAudio(a.id, true) { x -> x.copy(fadeInMs = (it * 1000).toLong()) } }, onEnd = { vm.endLive() })
                DkSlider("Fade out", a.fadeOutMs / 1000f, 0f..maxFade, format = { "%.1fs".format(it) },
                    onChange = { vm.updateAudio(a.id, true) { x -> x.copy(fadeOutMs = (it * 1000).toLong()) } }, onEnd = { vm.endLive() })
            }
        }
    }
}

@Composable
fun VoicePanel(vm: EditorViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var startAt by remember { mutableLongStateOf(0L) }
    val levels = remember { mutableStateListOf<Float>() }
    var elapsed by remember { mutableLongStateOf(0L) }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; if (!it) vm.toast("Microphone permission is needed to record") }

    fun stop() {
        val r = recorder ?: return
        recorder = null
        vm.preview.pause()
        scope.launch {
            withContext(Dispatchers.IO) { r.stop() }
            file?.let { vm.addVoiceover(it.absolutePath, r.durationMs, startAt) }
        }
    }
    fun start() {
        if (!granted) { perm.launch(Manifest.permission.RECORD_AUDIO); return }
        val dir = File(ctx.filesDir, "voice").apply { mkdirs() }
        val f = File(dir, "vo_${System.currentTimeMillis()}.wav")
        file = f
        levels.clear()
        startAt = vm.playhead
        val r = VoiceRecorder(f) { lv -> scope.launch(Dispatchers.Main) { levels.add(lv); if (levels.size > 160) levels.removeAt(0) } }
        try { r.start() } catch (e: Throwable) { vm.toast("Microphone unavailable: ${e.message}"); return }
        recorder = r
        vm.preview.play() // narrate while the video plays
    }
    LaunchedEffect(recorder) {
        while (recorder != null) { elapsed = recorder?.durationMs ?: 0; delay(100) }
    }
    DisposableEffect(Unit) { onDispose { recorder?.let { r -> r.stop(); file?.let { vm.addVoiceover(it.absolutePath, r.durationMs, startAt) } } } }

    ToolPanel("Voiceover", { stop(); onDone() }) {
        Canvas(Modifier.fillMaxWidth().height(70.dp).background(DkColors.Panel2, RoundedCornerShape(10.dp))) {
            val n = levels.size
            val bw = size.width / 160f
            levels.forEachIndexed { i, v ->
                val h = (v * size.height * 0.9f).coerceAtLeast(2f)
                drawLine(DkColors.Audio, Offset(i * bw + bw / 2, size.height / 2 - h / 2), Offset(i * bw + bw / 2, size.height / 2 + h / 2), bw * 0.7f)
            }
            @Suppress("UNUSED_EXPRESSION") n
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(elapsed) + "." + ((elapsed % 1000) / 100), color = DkColors.Text, modifier = Modifier.width(70.dp))
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(if (recorder != null) DkColors.Danger else Color.White)
                    .clickable { if (recorder != null) stop() else start() },
                contentAlignment = Alignment.Center,
            ) {
                if (recorder != null) Box(Modifier.size(22.dp).background(Color.White, RoundedCornerShape(4.dp)))
                else Icon(Icons.Default.Mic, "Record", tint = Color.Black, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(70.dp))
        }
        Text(if (recorder != null) "Recording… tap to stop" else "Recording starts at the playhead", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
    }
}

@Composable
fun SfxPanel(vm: EditorViewModel, pickers: Pickers, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cat by remember { mutableStateOf(SfxLibrary.categories.first()) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playingId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    fun preview(id: String) {
        player?.release(); player = null
        if (playingId == id) { playingId = null; return }
        scope.launch {
            val f = withContext(Dispatchers.IO) { SfxLibrary.file(ctx, id) }
            player = MediaPlayer().apply { setDataSource(f.absolutePath); setOnCompletionListener { playingId = null }; prepare(); start() }
            playingId = id
        }
    }
    ToolPanel("Sound FX", onDone) {
        ChipRow {
            SfxLibrary.categories.forEach { c -> Chip(c, cat == c) { cat = c } }
            Chip("+ Import", false) { pickers.sfx(); onDone() }
        }
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(SfxLibrary.all.filter { it.category == cat }, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { preview(s.id) }) {
                        Icon(if (playingId == s.id) Icons.Default.Stop else Icons.Default.PlayArrow, "Preview", tint = DkColors.Text)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = DkColors.Text, fontSize = 14.sp)
                        Text(formatSec(s.durationMs), color = DkColors.TextDim, fontSize = 11.sp)
                    }
                    TextButton(onClick = { vm.addSfx(s.id); onDone() }) { Text("Use", color = DkColors.Yellow) }
                }
            }
        }
    }
}
