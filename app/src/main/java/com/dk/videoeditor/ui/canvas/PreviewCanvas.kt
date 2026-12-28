package com.dk.videoeditor.ui.canvas

import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Compare
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.render.ItemBounds
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.theme.DkColors
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Screenshot tests only: a sample frame drawn where the video surface is (null in the app). */
/** Screenshot tests: the plain (ungraded) sample frame for the filter cards. */
val LocalPreviewSource = staticCompositionLocalOf<androidx.compose.ui.graphics.ImageBitmap?> { null }
val LocalPreviewPlaceholder = staticCompositionLocalOf<androidx.compose.ui.graphics.ImageBitmap?> { null }

/** Live doodle drawing state shared between the canvas and the Doodle panel. */
class DoodleState {
    val strokes = mutableStateListOf<DoodleStroke>()
    var current by mutableStateOf<List<Pair<Float, Float>>>(emptyList())
    var color by mutableIntStateOf(0xFFFFD60A.toInt())
    var width by mutableFloatStateOf(0.012f)
    var eraser by mutableStateOf(false)
}

@Composable
fun PreviewCanvas(
    vm: EditorViewModel,
    modifier: Modifier = Modifier,
    editingTextId: String? = null,
    doodle: DoodleState? = null,
) {
    val p = vm.project
    val aspect = p.settings.aspect.ratio
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 1f).clipToBounds().background(Color(0xFF0B0B0C))) {
            VideoSurface(vm)
            BridgeLayer(vm)
            StillLayer(vm)
            LocalPreviewPlaceholder.current?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
            OverlayLayer(vm, editingTextId, doodle)
        }
        // phones: small, unobtrusive overlay pills so the video stays visible
        val compact = com.dk.videoeditor.ui.isCompactWidth()
        val edge = if (compact) 4.dp else 8.dp
        if (p.clips.isNotEmpty() && doodle == null) PreviewQualityChip(vm, Modifier.align(Alignment.BottomStart).padding(edge), compact)
        if (p.clips.isNotEmpty() && doodle == null) LookBadge(vm, Modifier.align(Alignment.TopStart).padding(edge), compact)
        if (p.clips.isNotEmpty() && doodle == null) {
            val filled = vm.isClipFilled()
            Row(
                Modifier.align(Alignment.BottomEnd).padding(edge)
                    .clip(RoundedCornerShape(14.dp)).background(Color(if (compact) 0x991C1C1E else 0xCC1C1C1E))
                    .clickable { vm.toggleFit() }.padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 3.dp else 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (filled) Icons.Default.FitScreen else Icons.Default.Fullscreen, null, tint = DkColors.Yellow, modifier = Modifier.size(if (compact) 12.dp else 16.dp))
                Text(if (filled) " Fit" else " Fill", color = Color.White, fontSize = if (compact) 10.sp else 12.sp)
            }
        }
    }
}

/** GPU still-frame preview shown while paused: every edit is visible instantly. */
@Composable
private fun StillLayer(vm: EditorViewModel) {
    val still by vm.preview.still.collectAsState()
    val playing by vm.preview.playing.collectAsState()
    val scrubbing by vm.preview.scrubbing.collectAsState()
    if (playing) return // nothing to show while playing; avoids recomposing ~60x per second
    val t by vm.preview.position.collectAsState()
    val params by vm.preview.paramsFlow.collectAsState()
    val f = still
    val show = f != null && !scrubbing && f.timelineMs == t
    if (!show) return
    AndroidView(
        factory = { c -> StillPreviewView(c).apply { setFrames { vm.preview.transitionFrames.peek(it) } } },
        update = { v -> v.setFrame(f!!.bitmap); v.setParams(params) },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * While playing near a transition cut: a transparent GL view (shaders already compiled) that draws the
 * cut from pre-decoded frames if the video decoder needs a moment there, so the picture never freezes.
 */
@Composable
private fun BridgeLayer(vm: EditorViewModel) {
    val armed by vm.preview.bridgeArmed.collectAsState()
    val bridge by vm.preview.bridge.collectAsState()
    if (!armed && bridge == null) return
    AndroidView(
        factory = { c -> StillPreviewView(c, translucent = true).apply { setFrames { vm.preview.transitionFrames.peek(it) } } },
        update = { v ->
            val b = bridge
            if (b == null) v.clearFrame() else { v.setFrame(b.bitmap); v.setParams(b.params) }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun VideoSurface(vm: EditorViewModel) {
    val player by vm.preview.player.collectAsState()
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(true)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        },
        update = { it.player = player },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun OverlayLayer(vm: EditorViewModel, editingTextId: String?, doodle: DoodleState?) {
    // read in the draw phase only: playback redraws this canvas without recomposing the screen
    val tState = vm.preview.position.collectAsState()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val tick = vm.overlayTick
    val p = vm.project
    val sel = vm.selection

    val gestureMod = if (doodle != null) Modifier.pointerInput(doodle) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val pts = ArrayList<Pair<Float, Float>>()
            pts += (down.position.x / size.width) to (down.position.y / size.height)
            doodle.current = pts.toList()
            do {
                val e = awaitPointerEvent()
                e.changes.firstOrNull()?.let { ch ->
                    if (ch.positionChanged()) {
                        pts += (ch.position.x / size.width).coerceIn(0f, 1f) to (ch.position.y / size.height).coerceIn(0f, 1f)
                        doodle.current = pts.toList()
                        ch.consume()
                    }
                }
            } while (e.changes.any { it.pressed })
            if (pts.size == 1) pts += pts[0].first + 0.001f to pts[0].second
            doodle.strokes += DoodleStroke(pts.toList(), doodle.color, doodle.width, doodle.eraser)
            doodle.current = emptyList()
        }
    } else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var moved = false
            var target = vm.selection
            // tap/drag on an unselected element selects it first
            val hit = hitTest(vm, down.position, size)
            if (hit != null && hit != target) { vm.selection = hit; target = hit }
            if (target == Selection.None || target is Selection.Audio || target is Selection.Adjustment || target is Selection.CaptionsTrack) {
                // drag on empty area does nothing; tap clears selection
                do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                if (hit == null) vm.selection = Selection.None
                return@awaitEachGesture
            }
            var totalMove = 0f
            do {
                val e = awaitPointerEvent()
                val pan = e.calculatePan()
                val zoom = e.calculateZoom()
                val rot = e.calculateRotation()
                totalMove += hypot(pan.x, pan.y)
                if (totalMove > 6f || zoom != 1f || rot != 0f) {
                    if (pan != Offset.Zero || zoom != 1f || rot != 0f) {
                        moved = true
                        val dx = pan.x / size.width
                        val dy = pan.y / size.height
                        vm.transformSelected(liveOnly = true) { tr ->
                            tr.copy(
                                x = (tr.x + dx).coerceIn(-0.5f, 1.5f),
                                y = (tr.y + dy).coerceIn(-0.5f, 1.5f),
                                scale = (tr.scale * zoom).coerceIn(0.05f, 10f),
                                rotation = snapRotation(tr.rotation + rot),
                            )
                        }
                    }
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (e.changes.any { it.pressed })
            if (moved) vm.endLive()
            else if (hit == null) vm.selection = Selection.None
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }.then(gestureMod)) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") tick
            val t = tState.value
            if (size.width == 0) return@Canvas
            val w = this.size.width.toInt(); val h = this.size.height.toInt()
            vm.renderer.draw(drawContext.canvas.nativeCanvas, p, t, w, h, sync = false, skipTextId = editingTextId)
            // live doodle preview
            doodle?.let { d ->
                (d.strokes + listOfNotNull(d.current.takeIf { it.isNotEmpty() }?.let { DoodleStroke(it, d.color, d.width, d.eraser) })).forEach { s ->
                    val path = Path()
                    s.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * w, y * h) else path.lineTo(x * w, y * h) }
                    drawPath(path, if (s.eraser) Color(0x88FFFFFF) else Color(s.color), style = Stroke(s.width * w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            // selection box
            if (doodle == null) boundsOf(vm, sel, t, w, h)?.let { b -> drawSelection(b) }
        }
    }
}

private fun snapRotation(r: Float): Float {
    var v = ((r % 360f) + 360f) % 360f
    for (s in listOf(0f, 90f, 180f, 270f, 360f)) if (kotlin.math.abs(v - s) < 3f) v = s % 360f
    return if (v > 180f) v - 360f else v
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSelection(b: ItemBounds) {
    val y = DkColors.Yellow
    rotate(b.rotation, Offset(b.cx, b.cy)) {
        val l = b.cx - b.w / 2; val tp = b.cy - b.h / 2
        drawRect(y, Offset(l, tp), androidx.compose.ui.geometry.Size(b.w, b.h), style = Stroke(width = 2.dp.toPx()))
        val r = 6.dp.toPx()
        listOf(Offset(l, tp), Offset(l + b.w, tp), Offset(l, tp + b.h), Offset(l + b.w, tp + b.h)).forEach {
            drawCircle(Color.White, r, it)
            drawCircle(y, r - 1.5.dp.toPx(), it)
        }
    }
}

/** Screen-space bounds of the current selection (clips use their fitted transform). */
fun boundsOf(vm: EditorViewModel, sel: Selection, t: Long, w: Int, h: Int): ItemBounds? {
    val p = vm.project
    return when (sel) {
        is Selection.Text -> p.texts.firstOrNull { it.id == sel.id }?.takeIf { t in it.startMs..it.endMs }?.let { vm.renderer.textBounds(it, t, w, h) }
        is Selection.Overlay -> p.overlays.firstOrNull { it.id == sel.id }?.takeIf { t in it.startMs..it.endMs }?.let { vm.renderer.overlayBounds(it, t, w, h) }
        is Selection.Clip -> {
            val idx = p.clips.indexOfFirst { it.id == sel.id }
            if (idx < 0) return null
            val c = p.clips[idx]
            val start = p.clipStartMs(idx)
            if (t < start || t > start + c.durationMs) return null
            clipBounds(c, t - start, w, h)
        }
        else -> null
    }
}

fun clipBounds(c: VideoClip, rel: Long, w: Int, h: Int): ItemBounds {
    val (tr, _) = interpolate(c.keyframes, c.transform, c.opacity, rel)
    val cw = c.width * (c.crop.right - c.crop.left)
    val ch = c.height * (c.crop.bottom - c.crop.top)
    val fit = minOf(w / cw, h / ch)
    return ItemBounds(tr.x * w, tr.y * h, cw * fit * tr.scale, ch * fit * tr.scale, tr.rotation)
}

private fun inside(b: ItemBounds, pt: Offset): Boolean {
    val a = Math.toRadians(-b.rotation.toDouble())
    val dx = pt.x - b.cx; val dy = pt.y - b.cy
    val rx = dx * cos(a) - dy * sin(a); val ry = dx * sin(a) + dy * cos(a)
    val pad = 24f
    return kotlin.math.abs(rx) <= b.w / 2 + pad && kotlin.math.abs(ry) <= b.h / 2 + pad
}

/** Topmost element under the finger: texts, then overlays (top lane first), then main clip. */
fun hitTest(vm: EditorViewModel, pt: Offset, size: IntSize): Selection? {
    val p = vm.project
    val t = vm.preview.position.value
    val w = size.width; val h = size.height
    if (w == 0) return null
    p.texts.filter { t in it.startMs..it.endMs }.sortedByDescending { it.lane }.forEach {
        if (inside(vm.renderer.textBounds(it, t, w, h), pt)) return Selection.Text(it.id)
    }
    p.overlays.filter { t in it.startMs..it.endMs && it.status == null }.sortedByDescending { it.lane }.forEach {
        if (inside(vm.renderer.overlayBounds(it, t, w, h), pt)) return Selection.Overlay(it.id)
    }
    p.clipAt(t)?.let { (idx, rel) ->
        val c = p.clips[idx]
        if (inside(clipBounds(c, rel, w, h), pt)) return Selection.Clip(c.id)
    }
    return null
}


/** Low / Medium / High / Ultra editing preview (the difference is visible right away). */
@Composable
private fun PreviewQualityChip(vm: EditorViewModel, modifier: Modifier, compact: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val q = vm.previewQuality
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(Color(if (compact) 0x991C1C1E else 0xCC1C1C1E))
                .clickable { open = true }.padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 3.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.HighQuality, null, tint = DkColors.Yellow, modifier = Modifier.size(if (compact) 12.dp else 16.dp))
            Text(if (compact) " ${q.edge}p" else " ${q.label} ${q.edge}p", color = Color.White, fontSize = if (compact) 10.sp else 12.sp)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, Modifier.background(Color(0xFF1C1C1E))) {
            Text("प्रीव्यू क्वालिटी (रुकने पर फ्रेम हमेशा HD)", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            com.dk.videoeditor.model.PreviewQuality.entries.forEach { o ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Column {
                            Text(o.label, color = if (o == q) DkColors.Yellow else Color.White, fontSize = 14.sp, fontWeight = if (o == q) FontWeight.Bold else FontWeight.Normal)
                            Text(o.hint, color = DkColors.TextDim, fontSize = 11.sp)
                        }
                    },
                    onClick = { open = false; if (o != q) vm.choosePreviewQuality(o) },
                )
            }
            Text("एक्सपोर्ट क्वालिटी अलग है (Next → क्वालिटी: HD / 2K / 4K)।", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
}


/** Everything that changes the look of the clip under the playhead, in Hindi (empty = plain video). */
fun appliedLooks(p: Project, t: Long): List<String> {
    val (idx, _) = p.clipAt(t) ?: return emptyList()
    val c = p.clips[idx]
    val out = ArrayList<String>()
    if (c.filterId != "none") out += "फ़िल्टर: " + com.dk.videoeditor.engine.opengl.FilterPresets.byId(c.filterId).name + " ${(c.filterIntensity * 100).toInt()}%"
    if (c.lutId != null && c.lutIntensity > 0.001f) out += "कलर ग्रेड: " + (com.dk.videoeditor.engine.lut.LutLibrary.info(c.lutId)?.name ?: "LUT")
    if (!c.grade.isIdentity) out += "रंग एडिट"
    if (c.fx != VideoFx.NONE) out += "इफ़ेक्ट: " + c.fx.label
    p.adjustments.filter { t >= it.startMs && t < it.endMs }.forEach { a -> out += if (a.isEffect) "इफ़ेक्ट: " + a.name else "एडजस्ट: " + a.name }
    return out
}

/**
 * Top-left of the preview: what is applied here ("लगा है: …") and a press-and-hold "पहले" button that shows
 * the original video, so the difference a filter / template / effect makes is always clear.
 */
@Composable
private fun LookBadge(vm: EditorViewModel, modifier: Modifier, compact: Boolean = false) {
    val t by vm.preview.position.collectAsState()
    val looks = remember(vm.project, t / 200) { appliedLooks(vm.project, t) }
    if (looks.isEmpty()) return
    var holding by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { vm.preview.compareOriginal = false } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(if (holding) Color(0xFFFFFFFF) else DkColors.Yellow)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        holding = true; vm.preview.compareOriginal = true
                        try { tryAwaitRelease() } finally { holding = false; vm.preview.compareOriginal = false }
                    })
                }
                .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 3.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compact) {
                // icon + short label, press and hold to see the original video
                Icon(Icons.Default.Compare, "पहले / बाद", tint = Color.Black, modifier = Modifier.size(12.dp))
                Text(if (holding) " असली" else " पहले/बाद", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            } else Text(if (holding) "असली वीडियो" else "दबाएँ: पहले / बाद", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        if (!holding) Text(
            if (compact) looks.first().substringAfter(": ") + (if (looks.size > 1) " +${looks.size - 1}" else "")
            else "लगा है: " + looks.joinToString(" · "),
            color = Color.White.copy(alpha = if (compact) 0.85f else 1f), fontSize = if (compact) 9.sp else 11.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (compact) 4.dp else 6.dp).widthIn(max = if (compact) 140.dp else 220.dp).clip(RoundedCornerShape(10.dp))
                .background(Color(if (compact) 0x661C1C1E else 0xCC1C1C1E)).padding(horizontal = if (compact) 5.dp else 8.dp, vertical = if (compact) 2.dp else 4.dp),
        )
    }
}
