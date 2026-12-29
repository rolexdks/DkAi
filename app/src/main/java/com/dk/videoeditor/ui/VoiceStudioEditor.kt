package com.dk.videoeditor.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.voice.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

// Studio palette (deep black, charcoal cards, yellow accent)
internal object Studio {
    val Bg = Color(0xFF0A0A0A)
    val Card = Color(0xFF161616)
    val Card2 = Color(0xFF1E1E1E)
    val Line = Color(0xFF2A2A2A)
    val Text = Color(0xFFF5F5F5)
    val Dim = Color(0xFF9E9E9E)
    val Yellow = Color(0xFFFFD600)
    val Gold = Color(0xFFFFC400)
    val Teal = Color(0xFF26C6DA)
    val Red = Color(0xFFFF3B30)
    val Lane = Color(0xFF101010)
}

enum class VoiceTab(val label: String, val icon: ImageVector) {
    TRIM("काट-छाँट", Icons.Default.ContentCut),
    FIX("सुधार", Icons.Default.AutoFixHigh),
    EQ("EQ", Icons.Default.Equalizer),
    TEMPLATE("टेम्प्लेट", Icons.Default.Dashboard),
    MUSIC("म्यूज़िक", Icons.Default.MusicNote),
    FX("इफ़ेक्ट", Icons.Default.AutoAwesome),
}

/** The project screen of Voice Studio (studio-grade mobile audio editor). */
@Composable
fun VoiceStudioProject(vm: VoiceStudioViewModel, p: VoiceProject, initialTab: VoiceTab = VoiceTab.FIX, showRecordSheet: Boolean = false) {
    val rec = vm.recorder
    val state = rec?.state?.collectAsState()?.value ?: RecState.IDLE
    var tab by remember { mutableStateOf(initialTab) }
    var sheet by remember { mutableStateOf(showRecordSheet) }
    var exportOpen by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    val selectMode = remember { mutableStateOf(false) }
    BackHandler { if (state == RecState.IDLE) vm.closeProject() }
    val view = LocalView.current
    DisposableEffect(state) {
        view.keepScreenOn = state != RecState.IDLE
        onDispose { view.keepScreenOn = false }
    }
    // close the sheet by itself when a recording was saved
    var wasRecording by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state != RecState.IDLE) wasRecording = true
        else if (wasRecording) { wasRecording = false; sheet = false }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Studio.Bg).systemBarsPadding()) {
        val land = maxWidth > maxHeight && maxWidth >= 600.dp
        val tablet = minOf(maxWidth, maxHeight) >= 600.dp
        // fixed tool-panel height: changing tabs never moves the timeline
        val panelH: Dp = if (land) 0.dp else (maxHeight * (if (tablet) 0.30f else 0.31f)).coerceIn(190.dp, 330.dp)
        Column(Modifier.fillMaxSize()) {
            StudioTopBar(vm, p, onExport = { exportOpen = true }, onRename = { rename = true })
            if (land) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(0.6f).fillMaxHeight()) {
                        StudioTimeline(vm, p, selectMode.value, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp))
                        PlaybackBar(vm, p, onRecord = { sheet = true })
                        PresetStrip(vm, p)
                    }
                    Column(Modifier.weight(0.4f).fillMaxHeight().padding(end = 10.dp)) {
                        ToolPanelBox(vm, p, tab, selectMode, Modifier.weight(1f).fillMaxWidth())
                        StudioDock(tab) { tab = it }
                    }
                }
            } else {
                StudioTimeline(vm, p, selectMode.value, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp))
                PlaybackBar(vm, p, onRecord = { sheet = true })
                PresetStrip(vm, p)
                ToolPanelBox(vm, p, tab, selectMode, Modifier.fillMaxWidth().height(panelH).padding(horizontal = 10.dp))
                StudioDock(tab) { tab = it }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 66.dp)) { ToastBar(vm) }
    }

    if (sheet && rec != null) RecordSheet(vm, rec, state, onClose = { if (state == RecState.IDLE) sheet = false })
    if (exportOpen) StudioExportDialog(p, onPick = { f, k -> exportOpen = false; vm.export(f, k) }, onClose = { exportOpen = false })
    if (rename) {
        var t by remember { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { rename = false }, containerColor = Studio.Card,
            title = { Text("नाम बदलें", color = Studio.Text) },
            text = { OutlinedTextField(t, { t = it.take(60) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(t); rename = false }) { Text("सहेजें", color = Studio.Yellow) } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("रहने दें", color = Studio.Dim) } },
        )
    }
    vm.silencePreview?.let { r ->
        AlertDialog(
            onDismissRequest = { vm.dismissSilence() }, containerColor = Studio.Card,
            title = { Text("${r.ranges.size} लंबी चुप्पियाँ मिलीं", color = Studio.Text) },
            text = {
                Text(
                    "कुल ${fmtPrecise(r.removedFrames)} हटेगा (टाइमलाइन पर लाल)। बोलने के बीच का छोटा रुकना बचा रहेगा। सीमा: ${SilenceFinder.dbLabel(r.thresholdDb)}।",
                    color = Studio.Dim, fontSize = 13.sp,
                )
            },
            confirmButton = { TextButton(onClick = { vm.applySilence() }) { Text("हटाएँ", color = Studio.Yellow) } },
            dismissButton = { TextButton(onClick = { vm.dismissSilence() }) { Text("रहने दें", color = Studio.Dim) } },
        )
    }
}

// ============================================================================ A. top bar
@Composable
private fun StudioTopBar(vm: VoiceStudioViewModel, p: VoiceProject, onExport: () -> Unit, onRename: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { vm.closeProject() }) { Icon(Icons.Default.ArrowBack, "वापस", tint = Studio.Text) }
        Column(Modifier.weight(1f).clickable(onClick = onRename)) {
            Text("वॉयस स्टूडियो", color = Studio.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(p.name, color = Studio.Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { vm.undo() }, enabled = vm.canUndo, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Undo, "पूर्ववत", tint = if (vm.canUndo) Studio.Text else Studio.Dim.copy(alpha = 0.4f), modifier = Modifier.size(21.dp))
        }
        IconButton(onClick = { vm.redo() }, enabled = vm.canRedo, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Redo, "दोबारा", tint = if (vm.canRedo) Studio.Text else Studio.Dim.copy(alpha = 0.4f), modifier = Modifier.size(21.dp))
        }
        BeforeAfterPill(vm.bypass) { vm.toggleBypass() }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.padding(end = 6.dp).clip(RoundedCornerShape(18.dp)).background(if (p.durationFrames > 0) Studio.Yellow else Studio.Card2)
                .clickable(enabled = p.durationFrames > 0, onClick = onExport).padding(horizontal = 14.dp, vertical = 8.dp),
        ) { Text("निकालें", color = if (p.durationFrames > 0) Color.Black else Studio.Dim, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
    }
}

/** "पहले/बाद": live bypass of the whole chain while it plays. */
@Composable
private fun BeforeAfterPill(bypass: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, if (bypass) Studio.Yellow else Studio.Line, RoundedCornerShape(16.dp))
            .background(Studio.Card).clickable(onClick = onClick).padding(horizontal = 3.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Seg("पहले", bypass)
        Seg("बाद", !bypass)
    }
}

@Composable
private fun Seg(label: String, on: Boolean) {
    Text(
        label, color = if (on) Color.Black else Studio.Dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) Studio.Yellow else Color.Transparent).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

// ============================================================================ C. 2-track timeline
private val RULER_H = 24.dp
private val RAIL_W = 92.dp

@Composable
private fun StudioTimeline(vm: VoiceStudioViewModel, p: VoiceProject, selectMode: Boolean, modifier: Modifier) {
    val playing by vm.player.playing.collectAsState()
    val pos by vm.player.pos.collectAsState()
    val total = p.durationFrames
    val viewTotal = maxOf(total, VoiceFormat.SR * 15L)
    val track = remember(p.clips, vm.peaks) { TrackPeaks.build(p, vm.peaks) }
    val bgm = p.bgm
    val bgmPeaks = bgm?.let { vm.peaks[it.sourceId] }
    val bgmName = bgm?.let { b -> p.source(b.sourceId)?.label }
    val view = remember { WaveView() }
    val playhead = if (playing) vm.playOffset + pos else vm.cursor
    val sel = vm.selection
    val silence = vm.silencePreview
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rulerPx = with(density) { RULER_H.toPx() }
    val hasBgm = bgm != null

    LaunchedEffect(viewTotal) { if (view.fpp > 0f) { if (view.fpp > view.maxFpp(viewTotal)) view.fit(viewTotal) else view.clamp(viewTotal) } }
    LaunchedEffect(playhead, playing) {
        if (playing && view.fpp > 0f) {
            val x = view.pxOf(playhead)
            if (x < 0 || x > view.widthPx * 0.9f) { view.left = playhead - view.widthPx * 0.15f * view.fpp; view.clamp(viewTotal) }
        }
    }

    Row(modifier.clip(RoundedCornerShape(14.dp)).background(Studio.Card)) {
        // ---------------- left rail
        Column(Modifier.width(RAIL_W).fillMaxHeight()) {
            Box(Modifier.height(RULER_H).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Text(fmtPrecise(playhead), color = Studio.Yellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
            }
            TrackRail("मुख्य आवाज़", Studio.Gold, p.voiceTrack, null, Modifier.weight(1.35f), { vm.toggleMute(false) }, { vm.toggleSolo(false) }, { vm.toggleLock(false) })
            if (hasBgm) TrackRail("बैकग्राउंड म्यूज़िक", Studio.Teal, p.bgmTrack, if (bgm!!.autoDuck) "(Auto-Duck)" else null, Modifier.weight(1f), { vm.toggleMute(true) }, { vm.toggleSolo(true) }, { vm.toggleLock(true) })
            else Spacer(Modifier.height(40.dp))
        }
        // ---------------- lanes
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val slop = LocalViewConfiguration.current.touchSlop
            val selModeState = rememberUpdatedState(selectMode)
            val totalState = rememberUpdatedState(viewTotal)
            val playingState = rememberUpdatedState(playing)
            Column(Modifier.fillMaxSize()) {
                Canvas(
                    Modifier.fillMaxWidth().weight(1f)
                        .onSizeChanged { sz ->
                            val first = view.fpp == 0f
                            view.widthPx = sz.width.toFloat().coerceAtLeast(1f)
                            if (first) view.fit(totalState.value) else view.clamp(totalState.value)
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val onRuler = down.position.y < rulerPx
                                val startX = down.position.x
                                val startFrame = view.frameAt(startX)
                                var dragging = false; var pinched = false
                                var lastDist = 0f
                                var totalDx = 0f; var totalDy = 0f
                                val wasPlaying = playingState.value
                                if (onRuler) { if (wasPlaying) vm.stopPlay(); vm.setCursorAt(startFrame) }
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) {
                                        if (onRuler) { if (wasPlaying) vm.playFromCursor() }
                                        else if (!dragging && !pinched) vm.setCursorAt(view.frameAt(startX))
                                        break
                                    }
                                    if (pressed.size >= 2) {
                                        val a = pressed[0].position; val b = pressed[1].position
                                        val d = hypot(a.x - b.x, a.y - b.y)
                                        if (lastDist > 0f && d > 0f) view.zoomAround(d / lastDist, (a.x + b.x) / 2, totalState.value)
                                        lastDist = d; pinched = true
                                        ev.changes.forEach { it.consume() }
                                        continue
                                    }
                                    lastDist = 0f
                                    val c = pressed[0]
                                    val dx = c.positionChange().x; val dy = c.positionChange().y
                                    totalDx += dx; totalDy += dy
                                    if (onRuler) { vm.setCursorAt(view.frameAt(c.position.x)); c.consume(); continue }
                                    if (!dragging && !pinched && abs(totalDx) > slop && abs(totalDx) > abs(totalDy)) dragging = true
                                    if (dragging) {
                                        if (selModeState.value) vm.select(startFrame, view.frameAt(c.position.x))
                                        else { view.left -= dx * view.fpp; view.clamp(totalState.value) }
                                        c.consume()
                                    }
                                }
                            }
                        },
                ) {
                    if (view.fpp <= 0f) return@Canvas
                    val fpp = view.fpp
                    val pf = VoiceRender.PEAK_FRAMES
                    val w = size.width
                    val lanesH = size.height - rulerPx
                    val voiceH = if (hasBgm) lanesH * 1.35f / 2.35f else lanesH
                    val bgmTop = rulerPx + voiceH
                    val bgmH = lanesH - voiceH
                    // ruler
                    drawRect(Color(0xFF121212), Offset.Zero, Size(w, rulerPx))
                    val pxPerSec = VoiceFormat.SR / fpp
                    val steps = floatArrayOf(0.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f, 600f, 1200f)
                    val step = steps.firstOrNull { it * pxPerSec >= 70f * density.density } ?: 1800f
                    val firstSec = (view.left / VoiceFormat.SR / step).toInt() * step
                    var sec = firstSec
                    val labelStyle = TextStyle(color = Studio.Dim, fontSize = 9.sp)
                    while (true) {
                        val x = (sec * VoiceFormat.SR - view.left) / fpp
                        if (x > w) break
                        if (x >= -40f) {
                            drawRect(Studio.Dim.copy(alpha = 0.7f), Offset(x, rulerPx - 7f * density.density), Size(1.2f, 7f * density.density))
                            val half = x + step * pxPerSec / 2
                            drawRect(Studio.Dim.copy(alpha = 0.35f), Offset(half, rulerPx - 4f * density.density), Size(1f, 4f * density.density))
                            val s = sec.roundToInt()
                            // measured without width limit: drawText(measurer, ...) throws when the label starts past the right edge
                            if (x + 3f < w) {
                                val lay = measurer.measure("%d:%02d".format(s / 60, s % 60), labelStyle, softWrap = false, maxLines = 1)
                                drawText(lay, topLeft = Offset(x + 3f, 2f))
                            }
                        }
                        sec += step
                    }
                    // lanes background
                    drawRect(Studio.Lane, Offset(0f, rulerPx), Size(w, voiceH))
                    if (hasBgm) drawRect(Color(0xFF0D1214), Offset(0f, bgmTop), Size(w, bgmH))
                    drawRect(Studio.Line, Offset(0f, rulerPx), Size(w, 1f))
                    if (hasBgm) drawRect(Studio.Line, Offset(0f, bgmTop), Size(w, 1f))
                    // silence preview + selected part + selection
                    silence?.ranges?.forEach { r ->
                        val x0 = view.pxOf(r[0]); val x1 = view.pxOf(r[1])
                        if (x1 >= 0 && x0 <= w) drawRect(SilenceRed.copy(alpha = 0.28f), Offset(x0, rulerPx), Size((x1 - x0).coerceAtLeast(1f), voiceH))
                    }
                    val st = VoiceEdit.starts(p.clips)
                    val ci = vm.selectedClip
                    if (ci in p.clips.indices) {
                        val x0 = view.pxOf(st[ci]); val x1 = view.pxOf(st[ci + 1])
                        drawRect(Studio.Yellow.copy(alpha = 0.07f), Offset(x0, rulerPx), Size(x1 - x0, voiceH))
                    }
                    if (sel != null) {
                        val x0 = view.pxOf(sel[0]); val x1 = view.pxOf(sel[1])
                        drawRect(SelBlue.copy(alpha = 0.28f), Offset(x0, rulerPx), Size(x1 - x0, voiceH))
                    }
                    // voice waveform (golden)
                    val vMid = rulerPx + voiceH / 2
                    val bar = 2f * density.density.coerceAtMost(2f)
                    val cols = (w / bar).toInt() + 1
                    val vMute = p.voiceTrack.mute
                    for (k in 0 until cols) {
                        val f0 = view.left + k * bar * fpp
                        if (f0 >= total) break
                        val a = (f0 / pf).toInt(); val b = ((f0 + bar * fpp) / pf).toInt().coerceAtLeast(a + 1)
                        val m = track.max(a, b)
                        val h = (m.coerceIn(0f, 1f) * (voiceH / 2 - 4f)).coerceAtLeast(0.8f)
                        val inSel = sel != null && f0 >= sel[0] && f0 < sel[1]
                        val col = when { inSel -> Color.White; vMute -> Studio.Dim.copy(alpha = 0.35f); else -> Studio.Gold }
                        drawRect(col, Offset(k * bar, vMid - h), Size(bar * 0.7f, h * 2))
                    }
                    for ((i, c) in p.clips.withIndex()) {
                        val x0 = view.pxOf(st[i]); val x1 = view.pxOf(st[i + 1])
                        if (x1 < 0 || x0 > w) continue
                        if (i > 0) drawRect(Color.White.copy(alpha = 0.5f), Offset(x0 - 0.75f, rulerPx), Size(1.5f, voiceH))
                        if (c.fadeInFrames > 0) drawFade(x0, x0 + c.fadeInFrames / fpp, rulerPx + voiceH, rising = true)
                        if (c.fadeOutFrames > 0) drawFade(x1 - c.fadeOutFrames / fpp, x1, rulerPx + voiceH, rising = false)
                    }
                    // music waveform (teal), drawn lower where auto-duck pulls it down
                    if (hasBgm && bgmPeaks != null && bgmPeaks.isNotEmpty()) {
                        val len = bgmPeaks.size.toLong() * pf
                        val bMid = bgmTop + bgmH / 2
                        val vol = 0.35f + 0.65f * bgm!!.volume / 100f
                        val bMute = p.bgmTrack.mute
                        for (k in 0 until cols) {
                            val f0 = (view.left + k * bar * fpp).toLong()
                            if (f0 >= total.coerceAtLeast(len.coerceAtMost(viewTotal))) break
                            val mf = if (bgm.loop) f0 % len else f0
                            if (mf >= len) break
                            val a = (mf / pf).toInt(); val b = ((mf + bar * fpp) / pf).toInt().coerceAtLeast(a + 1).coerceAtMost(bgmPeaks.size)
                            var m = 0f
                            for (q in a until b) if (bgmPeaks[q] > m) m = bgmPeaks[q]
                            var g = vol
                            if (bgm.autoDuck && f0 < total) {
                                val va = (f0 / pf).toInt()
                                if (track.max(va - 10, va + 25) > 0.05f) g *= 0.42f
                            }
                            val h = (m.coerceIn(0f, 1f) * g * (bgmH / 2 - 3f)).coerceAtLeast(0.8f)
                            drawRect(if (bMute) Studio.Dim.copy(alpha = 0.3f) else Studio.Teal, Offset(k * bar, bMid - h), Size(bar * 0.7f, h * 2))
                        }
                    }
                    // playhead (white, with a handle on the ruler)
                    val px = view.pxOf(playhead)
                    if (px in -8f..w + 8f) {
                        drawRect(Color.White, Offset(px - 1f, rulerPx * 0.35f), Size(2f, size.height))
                        val hw = 6f * density.density
                        val path = Path().apply { moveTo(px - hw, 0f); lineTo(px + hw, 0f); lineTo(px + hw, rulerPx * 0.45f); lineTo(px, rulerPx * 0.8f); lineTo(px - hw, rulerPx * 0.45f); close() }
                        drawPath(path, Color.White)
                    }
                }
                if (!hasBgm) AddMusicStrip(vm)
            }
            if (total <= 0L) Text(
                "लाल \"रिकॉर्ड\" दबाएँ या काट-छाँट में फ़ाइल लाएँ",
                color = Studio.Dim, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(bottom = if (hasBgm) 40.dp else 30.dp),
            )
        }
    }
}

@Composable
private fun TrackRail(name: String, color: Color, f: TrackFlags, badge: String?, modifier: Modifier, onMute: () -> Unit, onSolo: () -> Unit, onLock: () -> Unit) {
    Column(modifier.fillMaxWidth().background(Color(0xFF131313)).border(0.5.dp, Studio.Line).padding(start = 8.dp, end = 4.dp, top = 6.dp), verticalArrangement = Arrangement.Top) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(5.dp))
            Text(name, color = Studio.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 13.sp)
        }
        if (badge != null) Text(badge, color = Studio.Teal, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 1.dp))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            RailBtn(if (f.mute) Icons.Default.VolumeOff else Icons.Default.VolumeUp, "म्यूट", f.mute, onMute)
            RailBtn(Icons.Default.Headphones, "सोलो", f.solo, onSolo)
            RailBtn(if (f.lock) Icons.Default.Lock else Icons.Default.LockOpen, "लॉक", f.lock, onLock)
        }
    }
}

@Composable
private fun RailBtn(icon: ImageVector, desc: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(if (on) Studio.Yellow else Studio.Card2).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = if (on) Color.Black else Studio.Dim, modifier = Modifier.size(14.dp)) }
}

@Composable
private fun AddMusicStrip(vm: VoiceStudioViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importBgm(uri) }
    Row(
        Modifier.fillMaxWidth().height(40.dp).padding(6.dp).clip(RoundedCornerShape(8.dp))
            .border(1.dp, Studio.Teal.copy(alpha = 0.45f), RoundedCornerShape(8.dp)).background(Studio.Teal.copy(alpha = 0.06f))
            .clickable { runCatching { picker.launch(arrayOf("audio/*")) } },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Add, null, tint = Studio.Teal, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("बैकग्राउंड म्यूज़िक जोड़ें", color = Studio.Teal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ============================================================================ D. playback bar
@Composable
private fun PlaybackBar(vm: VoiceStudioViewModel, p: VoiceProject, onRecord: () -> Unit) {
    val playing by vm.player.playing.collectAsState()
    val pos by vm.player.pos.collectAsState()
    val playhead = if (playing) vm.playOffset + pos else vm.cursor
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (p.durationFrames > 0) Studio.Yellow else Studio.Card2)
                .clickable(enabled = p.durationFrames > 0) { if (playing) vm.stopPlay() else vm.playFromCursor() },
            contentAlignment = Alignment.Center,
        ) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "रोकें" else "चलाएँ", tint = Color.Black, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.width(12.dp))
        Text(
            "${formatTime(VoiceFormat.framesToMs(playhead))} / ${formatTime(p.durationMs)}",
            color = Studio.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
        )
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(Studio.Red).clickable { vm.stopPlay(); onRecord() }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(Color.White))
            Spacer(Modifier.width(6.dp))
            Text("रिकॉर्ड", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(Studio.Card2).border(1.dp, Studio.Line, RoundedCornerShape(18.dp))
                .clickable(enabled = p.durationFrames > 0) {
                    if (playing) { vm.stopPlay(); vm.setCursorAt(playhead) }
                    vm.split()
                }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.ContentCut, null, tint = Studio.Text, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text("काटें", color = Studio.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ============================================================================ E. preset strip
@Composable
private fun PresetStrip(vm: VoiceStudioViewModel, p: VoiceProject) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VoicePresets.all.forEach { pr ->
            val on = p.fx.preset == pr.id
            Row(
                Modifier.clip(RoundedCornerShape(18.dp)).background(if (on) Studio.Yellow else Studio.Card)
                    .border(1.dp, if (on) Studio.Yellow else Studio.Line, RoundedCornerShape(18.dp))
                    .clickable { vm.applyPreset(pr.id) }.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (on) { Icon(Icons.Default.Check, null, tint = Color.Black, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                Text(pr.name, color = if (on) Color.Black else Studio.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

// ============================================================================ G. dock
@Composable
private fun StudioDock(tab: VoiceTab, onTab: (VoiceTab) -> Unit) {
    Row(Modifier.fillMaxWidth().height(62.dp).background(Studio.Bg).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        VoiceTab.entries.forEach { t ->
            val on = t == tab
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable { onTab(t) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) Studio.Yellow.copy(alpha = 0.16f) else Color.Transparent).padding(horizontal = 12.dp, vertical = 3.dp)) {
                    Icon(t.icon, null, tint = if (on) Studio.Yellow else Studio.Dim, modifier = Modifier.size(21.dp))
                }
                Text(t.label, color = if (on) Studio.Yellow else Studio.Dim, fontSize = 10.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

// ============================================================================ F. tool panel (fixed height)
@Composable
private fun ToolPanelBox(vm: VoiceStudioViewModel, p: VoiceProject, tab: VoiceTab, selectMode: MutableState<Boolean>, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Studio.Card).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp)) {
        when (tab) {
            VoiceTab.TRIM -> TrimPanel(vm, p, selectMode)
            VoiceTab.FIX -> FixPanel(vm, p)
            VoiceTab.EQ -> EqPanel(vm, p)
            VoiceTab.TEMPLATE -> TemplatePanel(vm, p)
            VoiceTab.MUSIC -> MusicPanel(vm, p)
            VoiceTab.FX -> EffectPanel(vm, p)
        }
    }
}

@Composable
private fun PanelTitle(t: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t, color = Studio.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun SmallAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label, color = if (enabled) Studio.Yellow else Studio.Dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Studio.Line, RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Slider row: name, short detail, value on the right. */
@Composable
private fun StudioSlider(
    label: String, detail: String?, value: Float, range: ClosedFloatingPointRange<Float>, readout: String,
    enabled: Boolean = true, steps: Int = 0, onChange: (Float) -> Unit, onDone: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Studio.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
            Text(readout, color = Studio.Yellow, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        if (detail != null) Text(detail, color = Studio.Dim, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Slider(
            value = value, onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range, steps = steps, enabled = enabled,
            modifier = Modifier.fillMaxWidth().height(30.dp),
            colors = SliderDefaults.colors(thumbColor = Studio.Yellow, activeTrackColor = Studio.Yellow, inactiveTrackColor = Studio.Line, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
        )
    }
}

// ---------------------------------------------------------------- 1. काट-छाँट
@Composable
private fun TrimPanel(vm: VoiceStudioViewModel, p: VoiceProject, selectMode: MutableState<Boolean>) {
    val total = p.durationFrames
    val has = total > 0 && vm.busy == null
    val sel = vm.selection
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importAudio(uri) }
    PanelTitle("काट-छाँट") { SmallAction("आवाज़ फ़ाइल लाएँ") { runCatching { importer.launch(arrayOf("audio/*", "video/*")) } } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val wm = Modifier.weight(1f)
            StudioTool(Icons.Default.CallSplit, "बाँटें", has, modifier = wm) { vm.split() }
            StudioTool(Icons.Default.SelectAll, "हिस्सा चुनें", has, on = selectMode.value, modifier = wm) { selectMode.value = !selectMode.value; if (!selectMode.value) vm.clearSelection() }
            StudioTool(Icons.Default.ContentCut, "काटें", has && sel != null, modifier = wm) { vm.cutSelection() }
            StudioTool(Icons.Default.ContentCopy, "कॉपी", has && sel != null, modifier = wm) { vm.copySelection() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val wm = Modifier.weight(1f)
            StudioTool(Icons.Default.ContentPaste, "चिपकाएँ", vm.clipboard.isNotEmpty(), modifier = wm) { vm.paste() }
            StudioTool(Icons.Default.Delete, "हटाएँ", has && sel != null, modifier = wm) { vm.deleteSelection() }
            StudioTool(Icons.Default.Link, "जोड़ें", has && vm.selectedClip in 0 until p.clips.lastIndex, modifier = wm) { vm.joinWithNext() }
            Spacer(wm)
        }
    }
    Text(
        if (selectMode.value) "टाइमलाइन पर उँगली खींचकर हिस्सा चुनें" else if (sel != null) "चुना: ${fmtPrecise(sel[1] - sel[0])}" else "रूलर खींचकर प्लेहेड रखें · दो उँगलियों से ज़ूम",
        color = if (sel != null) SelBlue else Studio.Dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
    )
    var fin by remember(p.clips) { mutableFloatStateOf((p.clips.firstOrNull()?.fadeInMs ?: 0) / 1000f) }
    var fout by remember(p.clips) { mutableFloatStateOf((p.clips.lastOrNull()?.fadeOutMs ?: 0) / 1000f) }
    StudioSlider("फ़ेड इन", "आवाज़ धीरे शुरू हो", fin, 0f..5f, "%.1f s".format(fin), enabled = has, onChange = { fin = (it * 10).roundToInt() / 10f }) { vm.setTrackFades((fin * 1000).toInt(), (fout * 1000).toInt()) }
    StudioSlider("फ़ेड आउट", "आवाज़ धीरे खत्म हो", fout, 0f..5f, "%.1f s".format(fout), enabled = has, onChange = { fout = (it * 10).roundToInt() / 10f }) { vm.setTrackFades((fin * 1000).toInt(), (fout * 1000).toInt()) }
    Spacer(Modifier.height(6.dp))
    var thr by remember { mutableFloatStateOf(-45f) }
    var minPause by remember { mutableFloatStateOf(0.8f) }
    PanelTitle("चुप्पी हटाएँ") { SmallAction("ढूँढें", enabled = has) { vm.findSilence(SilenceFinder.Settings((minPause * 1000).toInt(), ((minPause * 1000).toInt() - 500).coerceIn(100, 300), thr)) } }
    StudioSlider("आवाज़ की सीमा", "इससे धीमी आवाज़ चुप्पी मानी जाएगी", thr, -60f..-30f, "${thr.toInt()} dB", onChange = { thr = it.roundToInt().toFloat() }) {}
    StudioSlider("कम से कम रुकना", "इससे लंबी चुप्पी ही हटेगी", minPause, 0.4f..3f, "%.1f s".format(minPause), onChange = { minPause = (it * 10).roundToInt() / 10f }) {}
}

@Composable
private fun StudioTool(icon: ImageVector, label: String, enabled: Boolean, on: Boolean = false, modifier: Modifier = Modifier.width(68.dp), onClick: () -> Unit) {
    val fg = when { on -> Color.Black; enabled -> Studio.Text; else -> Studio.Dim.copy(alpha = 0.45f) }
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Studio.Yellow else Studio.Card2).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = fg, fontSize = 10.5.sp, maxLines = 1)
    }
}

// ---------------------------------------------------------------- 2. सुधार
@Composable
private fun FixPanel(vm: VoiceStudioViewModel, p: VoiceProject) {
    val fx = p.fx
    val lock = p.voiceTrack.lock
    PanelTitle("सुधार") { SmallAction("सब बंद", enabled = !lock) { vm.setFx(fx.copy(preset = null, denoise = 0, dereverb = 0, clarity = 0, loudness = 0)) } }
    StudioSlider("शोर हटाएँ (Denoise)", "पंखा, AC, हिस का शोर + 80Hz हाई-पास", fx.denoise.toFloat(), 0f..100f, "${fx.denoise}%", !lock,
        onChange = { vm.previewFx(fx.copy(preset = null, denoise = it.roundToInt())) }, onDone = vm::commitFx)
    StudioSlider("इको हटाएँ (De-Reverb)", "कमरे की गूँज कम करें", fx.dereverb.toFloat(), 0f..100f, "${fx.dereverb}%", !lock,
        onChange = { vm.previewFx(fx.copy(preset = null, dereverb = it.roundToInt())) }, onDone = vm::commitFx)
    StudioSlider("क्लैरिटी (Crisp)", "3–6kHz प्रेज़ेंस + हल्का डी-एसर (6–8kHz)", fx.clarity.toFloat(), 0f..100f, "${fx.clarity}%", !lock,
        onChange = { vm.previewFx(fx.copy(preset = null, clarity = it.roundToInt())) }, onDone = vm::commitFx)
    StudioSlider("लाउडनेस (Level)", "कंप्रेसर + -14 LUFS ऑटो-लेवल + -1 dBTP लिमिटर", fx.loudness.toFloat(), 0f..100f, "${fx.loudness}%", !lock,
        onChange = { vm.previewFx(fx.copy(preset = null, loudness = it.roundToInt())) }, onDone = vm::commitFx)
}

// ---------------------------------------------------------------- 3. EQ
@Composable
private fun EqPanel(vm: VoiceStudioViewModel, p: VoiceProject) {
    val fx = p.fx
    val lock = p.voiceTrack.lock
    PanelTitle("इक्वलाइज़र (EQ)") { SmallAction("रीसेट", enabled = !lock && fx.eq.any { it != 0f }) { vm.resetEq() } }
    Row(Modifier.fillMaxWidth().height(176.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        VoiceFx.EQ_LABELS.forEachIndexed { i, (hz, name) ->
            val v = fx.eqAt(i)
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text((if (v > 0) "+" else "") + "%.1f".format(v), color = if (v != 0f) Studio.Yellow else Studio.Dim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                VerticalFader(v, -12f..12f, enabled = !lock, modifier = Modifier.weight(1f).width(40.dp).padding(vertical = 4.dp),
                    onChange = { vm.previewFx(fx.withEq(i, (it * 2).roundToInt() / 2f)) }, onDone = vm::commitFx)
                Text(hz, color = Studio.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(name, color = Studio.Dim, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Studio fader: zero line in the middle, yellow fill to the value, drag or tap. */
@Composable
private fun VerticalFader(value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, modifier: Modifier, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val cur = rememberUpdatedState(value)
    val on = rememberUpdatedState(enabled)
    val change = rememberUpdatedState(onChange)
    val done = rememberUpdatedState(onDone)
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!on.value) return@awaitEachGesture
                fun at(y: Float) = (range.endInclusive - (y / size.height).coerceIn(0f, 1f) * (range.endInclusive - range.start))
                change.value(at(down.position.y)); down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    change.value(at(c.position.y)); c.consume()
                }
                done.value()
            }
        },
    ) {
        val cx = size.width / 2
        val tw = 6f * density
        val h = size.height
        fun y(v: Float) = (range.endInclusive - v) / (range.endInclusive - range.start) * h
        drawRoundRect(Studio.Line, Offset(cx - tw / 2, 0f), Size(tw, h), CornerRadius(tw))
        for (db in listOf(-12f, -6f, 0f, 6f, 12f)) drawRect(Studio.Dim.copy(alpha = if (db == 0f) 0.9f else 0.35f), Offset(cx - 11f * density, y(db) - 0.5f), Size(if (db == 0f) 22f * density else 6f * density, 1f))
        val y0 = y(0f); val yv = y(cur.value)
        drawRect(if (on.value) Studio.Yellow else Studio.Dim, Offset(cx - tw / 2, minOf(y0, yv)), Size(tw, abs(yv - y0)))
        val kh = 10f * density; val kw = 26f * density
        drawRoundRect(Color.White, Offset(cx - kw / 2, yv - kh / 2), Size(kw, kh), CornerRadius(3f * density))
        drawRect(Studio.Bg, Offset(cx - kw / 2 + 4f * density, yv - 0.75f), Size(kw - 8f * density, 1.5f))
    }
}

// ---------------------------------------------------------------- 4. टेम्प्लेट
@Composable
private fun TemplatePanel(vm: VoiceStudioViewModel, p: VoiceProject) {
    PanelTitle("टेम्प्लेट")
    val rows = VoicePresets.all.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { pr ->
                    val on = p.fx.preset == pr.id
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) Studio.Yellow.copy(alpha = 0.12f) else Studio.Card2)
                            .border(1.dp, if (on) Studio.Yellow else Studio.Line, RoundedCornerShape(12.dp)).clickable { vm.applyPreset(pr.id) }.padding(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(pr.name, color = if (on) Studio.Yellow else Studio.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                            if (on) Icon(Icons.Default.CheckCircle, null, tint = Studio.Yellow, modifier = Modifier.size(16.dp))
                        }
                        Text(pr.detail, color = Studio.Dim, fontSize = 10.5.sp, maxLines = 2, lineHeight = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("शोर ${pr.fx.denoise} · इको ${pr.fx.dereverb} · लेवल ${pr.fx.loudness}", color = Studio.Dim.copy(alpha = 0.8f), fontSize = 9.5.sp, maxLines = 1)
                        MiniEqCurve(pr.fx.eq, Modifier.fillMaxWidth().height(18.dp).padding(top = 3.dp), if (on) Studio.Yellow else Studio.Teal)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MiniEqCurve(eq: List<Float>, modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val n = eq.size.coerceAtLeast(2)
        val path = Path()
        for (i in 0 until n) {
            val x = i * size.width / (n - 1)
            val y = size.height / 2 - (eq.getOrElse(i) { 0f } / 12f) * size.height / 2
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawRect(Studio.Line, Offset(0f, size.height / 2), Size(size.width, 1f))
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * density))
    }
}

// ---------------------------------------------------------------- 5. म्यूज़िक
@Composable
private fun MusicPanel(vm: VoiceStudioViewModel, p: VoiceProject) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importBgm(uri) }
    val b = p.bgm
    if (b == null) {
        PanelTitle("बैकग्राउंड म्यूज़िक")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Studio.Teal.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                .clickable { runCatching { picker.launch(arrayOf("audio/*")) } }.padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.LibraryMusic, null, tint = Studio.Teal, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(6.dp))
            Text("म्यूज़िक जोड़ें", color = Studio.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("फ़ोन से कोई भी गाना / ऑडियो फ़ाइल चुनें", color = Studio.Dim, fontSize = 11.sp)
        }
        return
    }
    val lock = p.bgmTrack.lock
    val name = p.source(b.sourceId)?.label ?: "म्यूज़िक"
    PanelTitle("बैकग्राउंड म्यूज़िक") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallAction("बदलें", enabled = !lock) { runCatching { picker.launch(arrayOf("audio/*")) } }
            SmallAction("हटाएँ", enabled = !lock) { vm.removeBgm() }
        }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Studio.Card2).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.MusicNote, null, tint = Studio.Teal, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(name, color = Studio.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        p.source(b.sourceId)?.let { Text(formatTime(VoiceFormat.framesToMs(it.frames)), color = Studio.Dim, fontSize = 11.sp) }
    }
    Spacer(Modifier.height(6.dp))
    StudioSlider("म्यूज़िक वॉल्यूम", null, b.volume.toFloat(), 0f..100f, "${b.volume}%", !lock, onChange = { vm.previewBgm(b.copy(volume = it.roundToInt())) }, onDone = vm::commitBgm)
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("ऑटो-डक", color = Studio.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("बोलते समय म्यूज़िक ~18% पर, रुकने पर धीरे ऊपर", color = Studio.Dim, fontSize = 10.5.sp)
        }
        Switch(
            checked = b.autoDuck, onCheckedChange = { vm.setBgm(b.copy(autoDuck = it)) }, enabled = !lock,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Studio.Yellow, uncheckedTrackColor = Studio.Line),
        )
    }
    StudioSlider("फ़ेड इन", null, b.fadeInMs / 1000f, 0f..8f, "%.1f s".format(b.fadeInMs / 1000f), !lock, onChange = { vm.previewBgm(b.copy(fadeInMs = (it * 10).roundToInt() * 100)) }, onDone = vm::commitBgm)
    StudioSlider("फ़ेड आउट", null, b.fadeOutMs / 1000f, 0f..8f, "%.1f s".format(b.fadeOutMs / 1000f), !lock, onChange = { vm.previewBgm(b.copy(fadeOutMs = (it * 10).roundToInt() * 100)) }, onDone = vm::commitBgm)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("छोटा हो तो दोहराएँ (लूप)", color = Studio.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = b.loop, onCheckedChange = { vm.setBgm(b.copy(loop = it)) }, enabled = !lock,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Studio.Yellow, uncheckedTrackColor = Studio.Line))
    }
}

// ---------------------------------------------------------------- 6. इफ़ेक्ट
private enum class VoiceEffect(val label: String, val icon: ImageVector) {
    REVERB("हल्का रिवर्ब", Icons.Default.Waves),
    PITCH("पिच", Icons.Default.Tune),
    SPEED("स्पीड", Icons.Default.Speed),
    RADIO("रेडियो", Icons.Default.Radio),
    DEEP("डीप वॉयस", Icons.Default.RecordVoiceOver),
}

@Composable
private fun EffectPanel(vm: VoiceStudioViewModel, p: VoiceProject) {
    val fx = p.fx
    val lock = p.voiceTrack.lock
    var cur by remember { mutableStateOf(VoiceEffect.REVERB) }
    fun active(e: VoiceEffect) = when (e) {
        VoiceEffect.REVERB -> fx.reverb > 0; VoiceEffect.PITCH -> fx.pitch != 0f; VoiceEffect.SPEED -> fx.speed != 1f
        VoiceEffect.RADIO -> fx.radio > 0; VoiceEffect.DEEP -> fx.deep > 0
    }
    PanelTitle("इफ़ेक्ट") { SmallAction("सब हटाएँ", enabled = !lock) { vm.setFx(fx.copy(reverb = 0, pitch = 0f, speed = 1f, radio = 0, deep = 0)) } }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        VoiceEffect.entries.forEach { e ->
            val sel = e == cur
            Box {
                StudioTool(e.icon, e.label, true, on = sel) { cur = e }
                if (active(e)) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(7.dp).clip(CircleShape).background(if (sel) Color.Black else Studio.Yellow))
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    when (cur) {
        VoiceEffect.REVERB -> StudioSlider("रिवर्ब की मात्रा", "स्टूडियो जैसी हल्की गूँज", fx.reverb.toFloat(), 0f..100f, "${fx.reverb}%", !lock,
            onChange = { vm.previewFx(fx.copy(reverb = it.roundToInt())) }, onDone = vm::commitFx)
        VoiceEffect.PITCH -> StudioSlider("पिच", "आवाज़ ऊँची / नीची (सेमीटोन)", fx.pitch, -12f..12f, (if (fx.pitch > 0) "+" else "") + "%.1f".format(fx.pitch), !lock,
            onChange = { vm.previewFx(fx.copy(pitch = (it * 2).roundToInt() / 2f)) }, onDone = vm::commitFx)
        VoiceEffect.SPEED -> StudioSlider("स्पीड", "तेज़ / धीमा, पिच वही रहे", fx.speed, 0.5f..2f, "%.2fx".format(fx.speed), !lock,
            onChange = { vm.previewFx(fx.copy(speed = (it * 20).roundToInt() / 20f)) }, onDone = vm::commitFx)
        VoiceEffect.RADIO -> StudioSlider("रेडियो", "पुराने रेडियो / फ़ोन जैसी आवाज़", fx.radio.toFloat(), 0f..100f, "${fx.radio}%", !lock,
            onChange = { vm.previewFx(fx.copy(radio = it.roundToInt())) }, onDone = vm::commitFx)
        VoiceEffect.DEEP -> StudioSlider("डीप वॉयस", "भारी, गहरी आवाज़", fx.deep.toFloat(), 0f..100f, "${fx.deep}%", !lock,
            onChange = { vm.previewFx(fx.copy(deep = it.roundToInt())) }, onDone = vm::commitFx)
    }
    Text("बदलाव चलते-चलते सुनाई देते हैं · ऊपर \"पहले/बाद\" से तुलना करें", color = Studio.Dim, fontSize = 10.5.sp, modifier = Modifier.padding(top = 4.dp))
}

// ============================================================================ 8. export
@Composable
private fun StudioExportDialog(p: VoiceProject, onPick: (ExportFormat, Int?) -> Unit, onClose: () -> Unit) {
    var fmt by remember { mutableStateOf(ExportFormat.MP3) }
    var kbps by remember { mutableIntStateOf(320) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = Studio.Card,
        title = { Text("आवाज़ निकालें", color = Studio.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("आवाज़ + म्यूज़िक (ऑटो-डक के साथ), वही स्टूडियो चेन जो आप सुन रहे हैं · ${formatTime(VoiceFormat.framesToMs(MixStream.outputFrames(p)))}", color = Studio.Dim, fontSize = 12.sp)
                ExportFormat.values().forEach { f ->
                    val on = f == fmt
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, if (on) Studio.Yellow else Studio.Line, RoundedCornerShape(12.dp))
                            .clickable { fmt = f; if (f.bitrates.isNotEmpty() && kbps !in f.bitrates) kbps = f.bitrates.last() }.padding(10.dp),
                    ) {
                        Text(if (f == ExportFormat.M4A) "AAC (M4A)" else f.label, color = if (on) Studio.Yellow else Studio.Text, fontWeight = FontWeight.Bold)
                        Text(f.detail, color = Studio.Dim, fontSize = 11.sp)
                    }
                }
                if (fmt.bitrates.isNotEmpty()) {
                    Text("क्वालिटी (kbps)", color = Studio.Text, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        fmt.bitrates.forEach { k -> ToggleChip("$k", kbps == k) { kbps = k } }
                    }
                }
                Text("फ़ाइल Music/DK Voice में सहेजी जाएगी।", color = Studio.Dim, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onPick(fmt, if (fmt.bitrates.isEmpty()) null else kbps) }) { Text("निकालें", color = Studio.Yellow, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onClose) { Text("रहने दें", color = Studio.Dim) } },
    )
}
