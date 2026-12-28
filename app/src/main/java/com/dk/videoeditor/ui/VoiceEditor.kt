package com.dk.videoeditor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.voice.*
import kotlin.math.abs
import kotlin.math.hypot

private val SelBlue = Color(0xFF0A84FF)
private val SilenceRed = Color(0xFFFF453A)

/**
 * Peaks of the whole track (10 ms each) built from the parts' source peaks, plus a 16x smaller level
 * so a zoomed-out 2-hour track still draws in a fraction of a millisecond (lag-free while pinching).
 */
class TrackPeaks(val fine: FloatArray) {
    val coarse = FloatArray((fine.size + 15) / 16).also { c -> for (i in fine.indices) if (fine[i] > c[i / 16]) c[i / 16] = fine[i] }

    fun max(a: Int, b: Int): Float {
        var m = 0f
        val lo = a.coerceAtLeast(0); val hi = b.coerceAtMost(fine.size)
        if (hi - lo > 64) {
            var i = lo
            while (i < hi && i % 16 != 0) { if (fine[i] > m) m = fine[i]; i++ }
            while (i + 16 <= hi) { val v = coarse[i / 16]; if (v > m) m = v; i += 16 }
            while (i < hi) { if (fine[i] > m) m = fine[i]; i++ }
        } else for (i in lo until hi) if (fine[i] > m) m = fine[i]
        return m
    }

    companion object {
        fun build(p: VoiceProject, peaks: Map<String, FloatArray>): TrackPeaks {
            val pf = VoiceRender.PEAK_FRAMES
            val total = ((p.durationFrames + pf - 1) / pf).toInt()
            val out = FloatArray(total)
            var t = 0L
            for (c in p.clips) {
                val src = peaks[c.sourceId]
                if (src != null) {
                    var f = 0L
                    while (f < c.lengthFrames) {
                        val oi = ((t + f) / pf).toInt(); val si = ((c.startFrame + f) / pf).toInt()
                        if (oi < out.size && si < src.size && src[si] > out[oi]) out[oi] = src[si]
                        f += pf
                    }
                }
                t += c.lengthFrames
            }
            return TrackPeaks(out)
        }
    }
}

/** Zoom / scroll of the editor waveform (frames per pixel and the first visible frame). */
@Stable
class WaveView {
    var fpp by mutableFloatStateOf(0f)
    var left by mutableFloatStateOf(0f)
    var widthPx by mutableFloatStateOf(1f)

    fun fit(total: Long) { fpp = maxFpp(total); left = 0f }
    fun maxFpp(total: Long) = (total.toFloat() / widthPx).coerceAtLeast(MIN_FPP)
    fun clamp(total: Long) {
        fpp = fpp.coerceIn(MIN_FPP, maxFpp(total))
        left = left.coerceIn(0f, (total - fpp * widthPx).coerceAtLeast(0f))
    }
    fun zoomAround(factor: Float, px: Float, total: Long) {
        val anchor = left + px * fpp
        fpp = (fpp / factor).coerceIn(MIN_FPP, maxFpp(total))
        left = anchor - px * fpp
        clamp(total)
    }
    fun frameAt(px: Float) = (left + px * fpp).toLong()
    fun pxOf(frame: Long) = (frame - left) / fpp

    companion object { const val MIN_FPP = 60f } // 1.25 ms per pixel at the closest zoom
}

@Composable
fun VoiceEditorPanel(vm: VoiceStudioViewModel, p: VoiceProject, enabled: Boolean) {
    val playing by vm.player.playing.collectAsState()
    val pos by vm.player.pos.collectAsState()
    val total = p.durationFrames
    val track = remember(p.clips, vm.peaks) { TrackPeaks.build(p, vm.peaks) }
    val view = remember { WaveView() }
    var selectMode by remember { mutableStateOf(false) }
    var fadeDialog by remember { mutableStateOf(false) }
    var silenceDialog by remember { mutableStateOf(false) }
    val playhead = if (playing) vm.playOffset + pos else vm.cursor
    val sel = vm.selection
    val silence = vm.silencePreview

    // keep the view inside the track after edits; follow the playhead while playing
    LaunchedEffect(total) { if (view.fpp > 0f) { if (view.fpp > view.maxFpp(total)) view.fit(total) else view.clamp(total) } }
    LaunchedEffect(playhead, playing) {
        if (playing && view.fpp > 0f) {
            val x = view.pxOf(playhead)
            if (x < 0 || x > view.widthPx * 0.92f) { view.left = playhead - view.widthPx * 0.1f * view.fpp; view.clamp(total) }
        }
    }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DkColors.Panel).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("काट-छाँट", color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(
                if (sel != null) "चुना: ${fmtPrecise(sel[1] - sel[0])}" else "कर्सर ${fmtPrecise(playhead)} / ${fmtPrecise(total)}",
                color = if (sel != null) SelBlue else DkColors.TextDim, fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(6.dp))

        // ------------------------------------------------ waveform
        val slop = LocalViewConfiguration.current.touchSlop
        val selModeState = rememberUpdatedState(selectMode)
        val totalState = rememberUpdatedState(total)
        val enabledState = rememberUpdatedState(enabled)
        Canvas(
            Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B0B0D))
                .onSizeChanged { sz ->
                    val first = view.fpp == 0f
                    view.widthPx = sz.width.toFloat().coerceAtLeast(1f)
                    if (first) view.fit(totalState.value) else view.clamp(totalState.value)
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        val startFrame = view.frameAt(startX)
                        var dragging = false; var pinched = false
                        var lastDist = 0f
                        var totalDx = 0f; var totalDy = 0f
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                if (!dragging && !pinched && enabledState.value) vm.setCursorAt(view.frameAt(startX).coerceIn(0, totalState.value))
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
                            if (!dragging && !pinched && abs(totalDx) > slop && abs(totalDx) > abs(totalDy)) dragging = true
                            if (!dragging && !pinched && abs(totalDy) > slop && abs(totalDy) > abs(totalDx)) break // page scroll
                            if (dragging) {
                                if (selModeState.value && enabledState.value) vm.select(startFrame, view.frameAt(c.position.x))
                                else { view.left -= dx * view.fpp; view.clamp(totalState.value) }
                                c.consume()
                            }
                        }
                    }
                },
        ) {
            if (view.fpp <= 0f) return@Canvas
            val mid = size.height / 2
            val fpp = view.fpp
            val pf = VoiceRender.PEAK_FRAMES
            // silence that will be removed (preview)
            silence?.ranges?.forEach { r ->
                val x0 = view.pxOf(r[0]); val x1 = view.pxOf(r[1])
                if (x1 >= 0 && x0 <= size.width) drawRect(SilenceRed.copy(alpha = 0.28f), Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(1f), size.height))
            }
            // selected part
            val st = VoiceEdit.starts(p.clips)
            val ci = vm.selectedClip
            if (ci in p.clips.indices) {
                val x0 = view.pxOf(st[ci]); val x1 = view.pxOf(st[ci + 1])
                drawRect(DkColors.Yellow.copy(alpha = 0.08f), Offset(x0, 0f), Size(x1 - x0, size.height))
            }
            if (sel != null) {
                val x0 = view.pxOf(sel[0]); val x1 = view.pxOf(sel[1])
                drawRect(SelBlue.copy(alpha = 0.30f), Offset(x0, 0f), Size(x1 - x0, size.height))
            }
            // waveform bars (2 px columns)
            val bar = 2f
            val cols = (size.width / bar).toInt() + 1
            for (k in 0 until cols) {
                val f0 = view.left + k * bar * fpp
                if (f0 >= total) break
                val a = (f0 / pf).toInt(); val b = ((f0 + bar * fpp) / pf).toInt().coerceAtLeast(a + 1)
                val m = track.max(a, b)
                val h = (m.coerceIn(0f, 1f) * (mid - 2)).coerceAtLeast(0.6f)
                val inSel = sel != null && f0 >= sel[0] && f0 < sel[1]
                drawRect(if (inSel) Color.White else DkColors.Yellow.copy(alpha = 0.85f), Offset(k * bar, mid - h), Size(bar - 0.6f, h * 2))
            }
            // fades of each part (white curve) and part edges
            for ((i, c) in p.clips.withIndex()) {
                val x0 = view.pxOf(st[i]); val x1 = view.pxOf(st[i + 1])
                if (x1 < 0 || x0 > size.width) continue
                if (i > 0) drawRect(Color.White.copy(alpha = 0.55f), Offset(x0 - 0.75f, 0f), Size(1.5f, size.height))
                if (c.fadeInFrames > 0) drawFade(x0, x0 + c.fadeInFrames / fpp, size.height, rising = true)
                if (c.fadeOutFrames > 0) drawFade(x1 - c.fadeOutFrames / fpp, x1, size.height, rising = false)
            }
            // playhead / cursor
            val px = view.pxOf(playhead)
            if (px in -2f..size.width + 2f) drawRect(if (playing) Color(0xFF30D158) else Color.White, Offset(px - 1f, 0f), Size(2f, size.height))
        }
        // overview strip: where the visible window is in the whole track
        Canvas(Modifier.fillMaxWidth().height(6.dp).padding(top = 2.dp)) {
            if (total <= 0 || view.fpp <= 0f) return@Canvas
            drawRect(DkColors.Panel3, size = size)
            val x0 = view.left / total * size.width
            val w = (view.fpp * view.widthPx / total * size.width).coerceIn(4f, size.width)
            drawRect(DkColors.TextDim, Offset(x0, 0f), Size(w, size.height))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniIcon(Icons.Default.ZoomOut, "छोटा करें", enabled = total > 0) { view.zoomAround(0.5f, view.widthPx / 2, total) }
            MiniIcon(Icons.Default.ZoomIn, "बड़ा करें", enabled = total > 0) { view.zoomAround(2f, view.widthPx / 2, total) }
            MiniIcon(Icons.Default.FitScreen, "पूरा दिखाएँ", enabled = total > 0) { view.fit(total) }
            Spacer(Modifier.weight(1f))
            ToggleChip(if (selectMode) "खींचकर चुनें: चालू" else "खींचकर चुनें", selectMode) { selectMode = !selectMode }
        }
        Text(
            if (selectMode) "उँगली खींचकर हिस्सा चुनें · दो उँगलियों से ज़ूम · छूकर कर्सर रखें"
            else "दो उँगलियों से ज़ूम · खींचकर आगे-पीछे देखें · छूकर कर्सर रखें",
            color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))

        // ------------------------------------------------ tools (all real actions)
        val has = total > 0 && enabled
        val tools = rememberScrollState()
        Row(Modifier.fillMaxWidth().horizontalScroll(tools), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolBtn(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, if (playing) "रोकें" else if (sel != null) "चुना सुनें" else "यहाँ से सुनें", has) { if (playing) vm.stopPlay() else vm.playFromCursor() }
            ToolBtn(Icons.Default.CallSplit, "बाँटें", has) { vm.split() }
            ToolBtn(Icons.Default.SelectAll, "हिस्सा चुनें", has) { vm.selectPart() }
            ToolBtn(Icons.Default.Clear, "चुनाव हटाएँ", has && sel != null) { vm.clearSelection() }
            ToolBtn(Icons.Default.ContentCut, "काटें", has && sel != null) { vm.cutSelection() }
            ToolBtn(Icons.Default.ContentCopy, "कॉपी", has && sel != null) { vm.copySelection() }
            ToolBtn(Icons.Default.ContentPaste, "चिपकाएँ", enabled && vm.clipboard.isNotEmpty()) { vm.paste() }
            ToolBtn(Icons.Default.Delete, "हटाएँ", has && sel != null) { vm.deleteSelection() }
        }
        Spacer(Modifier.height(6.dp))
        val tools2 = rememberScrollState()
        val ci = vm.selectedClip
        Row(Modifier.fillMaxWidth().horizontalScroll(tools2), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolBtn(Icons.Default.Undo, "पूर्ववत", enabled && vm.canUndo) { vm.undo() }
            ToolBtn(Icons.Default.Redo, "दोबारा", enabled && vm.canRedo) { vm.redo() }
            ToolBtn(Icons.Default.ArrowBack, "आगे खिसकाएँ", has && ci > 0) { vm.moveSelected(-1) }
            ToolBtn(Icons.Default.ArrowForward, "पीछे खिसकाएँ", has && ci in 0 until p.clips.lastIndex) { vm.moveSelected(1) }
            ToolBtn(Icons.Default.Link, "अगले से जोड़ें", has && ci in 0 until p.clips.lastIndex) { vm.joinWithNext() }
            ToolBtn(Icons.Default.Gradient, "धीरे शुरू/खत्म", has) { fadeDialog = true }
            ToolBtn(Icons.Default.AutoFixHigh, "चुप्पी हटाएँ", has) { silenceDialog = true }
        }
        if (p.clips.size > 1) Text(
            "हिस्से: ${p.clips.size}" + (if (ci in p.clips.indices) " · चुना हिस्सा ${ci + 1} (${fmtPrecise(p.clips[ci].lengthFrames)})" else ""),
            color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
        )
        Text("मूल रिकॉर्डिंग कभी नहीं बदलती, हर बदलाव पूर्ववत हो सकता है।", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }

    if (fadeDialog) FadeDialog(vm, p, onClose = { fadeDialog = false })
    if (silenceDialog) SilenceDialog(onFind = { silenceDialog = false; vm.findSilence(it) }, onClose = { silenceDialog = false })
    silence?.let { r ->
        AlertDialog(
            onDismissRequest = { vm.dismissSilence() }, containerColor = DkColors.Panel,
            title = { Text("${r.ranges.size} लंबी चुप्पियाँ मिलीं", color = DkColors.Text) },
            text = {
                Text(
                    "कुल ${fmtPrecise(r.removedFrames)} हटेगा (लाल रंग में दिख रहा है)। बोलने के बीच का छोटा रुकना बचा रहेगा। " +
                        "आवाज़ की सीमा: ${SilenceFinder.dbLabel(r.thresholdDb)}।",
                    color = DkColors.TextDim, fontSize = 13.sp,
                )
            },
            confirmButton = { TextButton(onClick = { vm.applySilence() }) { Text("हटाएँ", color = DkColors.Yellow) } },
            dismissButton = { TextButton(onClick = { vm.dismissSilence() }) { Text("रहने दें", color = DkColors.TextDim) } },
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFade(x0: Float, x1: Float, h: Float, rising: Boolean) {
    val path = Path()
    val n = 24
    for (i in 0..n) {
        val t = i / n.toFloat()
        val g = ClipStream.fadeCurve(if (rising) t else 1f - t)
        val x = x0 + (x1 - x0) * t
        val y = h - g * h
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, Color.White, style = Stroke(width = 2f))
}

@Composable
private fun FadeDialog(vm: VoiceStudioViewModel, p: VoiceProject, onClose: () -> Unit) {
    val ci = vm.selectedClip
    var whole by remember { mutableStateOf(ci !in p.clips.indices) }
    val clip = p.clips.getOrNull(ci)
    var fin by remember(whole) { mutableFloatStateOf(((if (whole) p.clips.firstOrNull()?.fadeInMs else clip?.fadeInMs) ?: 0) / 1000f) }
    var fout by remember(whole) { mutableFloatStateOf(((if (whole) p.clips.lastOrNull()?.fadeOutMs else clip?.fadeOutMs) ?: 0) / 1000f) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = DkColors.Panel,
        title = { Text("धीरे शुरू / धीरे खत्म", color = DkColors.Text) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleChip("पूरी आवाज़", whole) { whole = true }
                    ToggleChip("चुना हिस्सा", !whole, enabled = clip != null) { whole = false }
                }
                Spacer(Modifier.height(10.dp))
                Text("धीरे शुरू: ${"%.1f".format(fin)} सेकंड", color = DkColors.Text, fontSize = 13.sp)
                Slider(fin, { fin = (it * 10).toInt() / 10f }, valueRange = 0f..5f)
                Text("धीरे खत्म: ${"%.1f".format(fout)} सेकंड", color = DkColors.Text, fontSize = 13.sp)
                Slider(fout, { fout = (it * 10).toInt() / 10f }, valueRange = 0f..5f)
                Text(if (whole) "पहले हिस्से की शुरुआत और आखिरी हिस्से के अंत पर लगेगा।" else "छुए गए हिस्से (${ci + 1}) पर लगेगा।", color = DkColors.TextDim, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (whole) vm.setTrackFades((fin * 1000).toInt(), (fout * 1000).toInt()) else vm.setFades((fin * 1000).toInt(), (fout * 1000).toInt())
                onClose()
            }) { Text("लगाएँ", color = DkColors.Yellow) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("रहने दें", color = DkColors.TextDim) } },
    )
}

@Composable
private fun SilenceDialog(onFind: (SilenceFinder.Settings) -> Unit, onClose: () -> Unit) {
    var minS by remember { mutableFloatStateOf(0.8f) }
    var keep by remember { mutableFloatStateOf(0.3f) }
    var auto by remember { mutableStateOf(true) }
    var thr by remember { mutableFloatStateOf(-45f) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = DkColors.Panel,
        title = { Text("लंबी चुप्पी हटाएँ", color = DkColors.Text) },
        text = {
            Column {
                Text("इससे लंबी चुप्पी हटे: ${"%.1f".format(minS)} सेकंड", color = DkColors.Text, fontSize = 13.sp)
                Slider(minS, { minS = (it * 10).toInt() / 10f }, valueRange = 0.4f..3f)
                Text("बीच में रुकना बचा रहे: ${"%.1f".format(keep)} सेकंड", color = DkColors.Text, fontSize = 13.sp)
                Slider(keep, { keep = (it * 20).toInt() / 20f }, valueRange = 0.1f..1f)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleChip("सीमा अपने आप", auto) { auto = true }
                    ToggleChip("सीमा खुद चुनें", !auto) { auto = false }
                }
                if (!auto) {
                    Text("इससे धीमी आवाज़ चुप्पी मानी जाए: ${thr.toInt()} dB", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Slider(thr, { thr = it.toInt().toFloat() }, valueRange = -60f..-30f)
                } else Text("कमरे के शोर को देखकर सीमा अपने आप तय होगी।", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                Text("पहले दिखाएँगे कि कितना हटेगा, फिर आप हाँ करेंगे।", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val k = (keep * 1000).toInt().coerceAtMost((minS * 1000).toInt() - 100)
                onFind(SilenceFinder.Settings((minS * 1000).toInt(), k, if (auto) null else thr))
            }) { Text("ढूँढें", color = DkColors.Yellow) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("रहने दें", color = DkColors.TextDim) } },
    )
}

@Composable
private fun ToolBtn(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val fg = if (enabled) DkColors.Text else DkColors.TextDim.copy(alpha = 0.45f)
    Column(
        Modifier.width(74.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, color = fg, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun MiniIcon(icon: ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2)) {
        Icon(icon, desc, tint = if (enabled) DkColors.Text else DkColors.TextDim, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ToggleChip(label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) DkColors.Yellow else DkColors.Panel2).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    ) { Text(label, color = when { on -> Color.Black; enabled -> DkColors.Text; else -> DkColors.TextDim }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
}

/** 1:23.4 style time (tenths of a second) for editing. */
fun fmtPrecise(frames: Long): String {
    val t = frames.coerceAtLeast(0) / (VoiceFormat.SR / 10)
    val s = t / 10
    return "%d:%02d.%d".format(s / 60, s % 60, t % 10)
}
