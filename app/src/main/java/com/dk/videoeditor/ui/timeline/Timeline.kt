package com.dk.videoeditor.ui.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.formatSec
import com.dk.videoeditor.ui.theme.DkColors
import kotlin.math.abs
import kotlin.math.roundToInt

private val TRACK_H = 44.dp
private val MAIN_H = 58.dp
private val HANDLE_W = 14.dp

/**
 * Multi-track timeline with a fixed centre playhead.
 * Unlimited lanes per track type; only visible items/thumbnails are composed (keeps it fast).
 */
@Composable
fun Timeline(vm: EditorViewModel, onAddAudio: () -> Unit, onAddClip: () -> Unit, modifier: Modifier = Modifier) {
    val p = vm.project
    val t by vm.preview.position.collectAsState()
    val density = LocalDensity.current
    var pxPerSec by remember { mutableFloatStateOf(with(density) { 64.dp.toPx() }) }
    var widthPx by remember { mutableIntStateOf(0) }
    val pxPerMs = pxPerSec / 1000f
    val center = widthPx / 2f
    val sel = vm.selection
    fun xOf(ms: Long) = center + (ms - t) * pxPerMs

    Box(
        modifier
            .fillMaxWidth()
            .background(DkColors.Bg)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(Unit) {
                // one finger: scrub; two fingers: pinch zoom
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    vm.preview.pause()
                    do {
                        val e = awaitPointerEvent()
                        val pressed = e.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val z = e.calculateZoom()
                            if (z != 1f) pxPerSec = (pxPerSec * z).coerceIn(8f, 2400f)
                            e.changes.forEach { it.consume() }
                        } else if (pressed.size == 1) {
                            val ch = pressed.first()
                            if (!ch.isConsumed) {
                                val dx = ch.positionChange().x
                                if (dx != 0f) {
                                    val cur = vm.preview.position.value
                                    vm.preview.seekTo((cur - dx / (pxPerSec / 1000f)).toLong())
                                }
                            }
                        }
                    } while (e.changes.any { it.pressed })
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Ruler(t, pxPerSec, widthPx)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
                // ---- overlay lanes (top)
                val overlayLanes = (p.overlays.maxOfOrNull { it.lane } ?: -1) + 1
                for (lane in overlayLanes - 1 downTo 0) {
                    Lane(TRACK_H) {
                        p.overlays.filter { it.lane == lane }.forEach { o ->
                            val label = o.status ?: when (o.kind) {
                                OverlayKind.STICKER_EMOJI -> "${o.emoji} Sticker"
                                OverlayKind.DOODLE -> "Doodle"
                                OverlayKind.CUTOUT_SEQUENCE -> "Cutout"
                                OverlayKind.VIDEO -> "▶ ${o.name}"
                                else -> o.name
                            }
                            Item(vm, Selection.Overlay(o.id), sel, o.startMs, o.durationMs, xOf(o.startMs), pxPerMs, widthPx, DkColors.Overlay, label, o.status != null) { w ->
                                if (o.kind == OverlayKind.PHOTO || o.kind == OverlayKind.VIDEO || o.kind == OverlayKind.STICKER_IMAGE) o.uri?.let { u ->
                                    if (o.kind == OverlayKind.VIDEO) Strip(vm, u, o.trimStartMs, 1f, false, w, pxPerMs, TRACK_H)
                                }
                            }
                        }
                    }
                }
                // ---- text lanes
                val textLanes = (p.texts.maxOfOrNull { it.lane } ?: -1) + 1
                for (lane in textLanes - 1 downTo 0) {
                    Lane(TRACK_H) {
                        p.texts.filter { it.lane == lane }.forEach { x ->
                            Item(vm, Selection.Text(x.id), sel, x.startMs, x.durationMs, xOf(x.startMs), pxPerMs, widthPx, DkColors.TextTrack, "T  ${x.text.ifBlank { "Text" }}") {}
                        }
                    }
                }
                // ---- captions
                if (p.captions.segments.isNotEmpty()) {
                    Lane(TRACK_H) {
                        p.captions.segments.forEach { c ->
                            val x = xOf(c.startMs)
                            val w = (c.endMs - c.startMs) * pxPerMs
                            if (x + w < 0 || x > widthPx) return@forEach
                            val selected = sel == Selection.CaptionsTrack
                            Box(
                                Modifier.offset { IntOffset(x.roundToInt(), 0) }
                                    .width(with(density) { w.coerceAtLeast(4f).toDp() }).fillMaxHeight().padding(vertical = 3.dp, horizontal = 1.dp)
                                    .clip(RoundedCornerShape(6.dp)).background(DkColors.Caption)
                                    .then(if (selected) Modifier.border(2.dp, DkColors.Yellow, RoundedCornerShape(6.dp)) else Modifier)
                                    .clickable { vm.selection = Selection.CaptionsTrack },
                            ) { Text(c.text.ifBlank { "…" }, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp).align(Alignment.CenterStart)) }
                        }
                    }
                }
                // ---- adjustment lanes
                val adjLanes = (p.adjustments.maxOfOrNull { it.lane } ?: -1) + 1
                for (lane in adjLanes - 1 downTo 0) {
                    Lane(TRACK_H) {
                        p.adjustments.filter { it.lane == lane }.forEach { a ->
                            Item(vm, Selection.Adjustment(a.id), sel, a.startMs, a.durationMs, xOf(a.startMs), pxPerMs, widthPx, DkColors.Adjust, "◐ ${a.name}") {}
                        }
                    }
                }
                // ---- audio lanes
                val audioLanes = (p.audio.maxOfOrNull { it.lane } ?: -1) + 1
                if (audioLanes == 0) {
                    Lane(TRACK_H) {
                        Row(
                            Modifier.offset { IntOffset(center.roundToInt() + 8, 0) }.padding(vertical = 5.dp).clip(RoundedCornerShape(8.dp))
                                .background(DkColors.Panel2).clickable(onClick = onAddAudio).padding(horizontal = 12.dp).fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Add, null, tint = DkColors.Text, modifier = Modifier.size(16.dp))
                            Text(" Add audio", color = DkColors.Text, fontSize = 12.sp)
                        }
                    }
                }
                for (lane in 0 until audioLanes) {
                    Lane(TRACK_H) {
                        p.audio.filter { it.lane == lane }.forEach { a ->
                            val status = vm.analysing[a.uri]
                            Item(vm, Selection.Audio(a.id), sel, a.startMs, a.durationMs, xOf(a.startMs), pxPerMs, widthPx, DkColors.Audio, status ?: a.name, status != null) { w ->
                                Waveform(vm.waveforms[a.uri], a, w, pxPerMs)
                            }
                        }
                    }
                }
                // ---- main video track
                Lane(MAIN_H) {
                    var acc = 0L
                    p.clips.forEach { c ->
                        val start = acc
                        acc += c.durationMs
                        Item(vm, Selection.Clip(c.id), sel, start, c.durationMs, xOf(start), pxPerMs, widthPx, DkColors.Panel3, null, main = true, badge = formatSec(c.durationMs)) { w ->
                            Strip(vm, c.uri, 0, c.speed, c.reversed, w, pxPerMs, MAIN_H, c)
                        }
                    }
                    val endX = xOf(acc)
                    Box(
                        Modifier.offset { IntOffset((if (p.clips.isEmpty()) center - with(density) { 22.dp.toPx() } else endX + 8f).roundToInt(), 0) }
                            .padding(vertical = 9.dp).size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).clickable(onClick = onAddClip),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Add, "Add clip", tint = Color.Black) }
                }
            }
        }
        // fixed centre playhead
        Box(Modifier.align(Alignment.TopCenter).padding(top = 2.dp).width(2.dp).fillMaxHeight().background(Color.White))
    }
}

@Composable
private fun Ruler(t: Long, pxPerSec: Float, widthPx: Int) {
    Canvas(Modifier.fillMaxWidth().height(22.dp)) {
        val center = size.width / 2f
        val stepSec = when { pxPerSec > 600 -> 0.25f; pxPerSec > 250 -> 0.5f; pxPerSec > 90 -> 1f; pxPerSec > 40 -> 2f; pxPerSec > 18 -> 5f; else -> 10f }
        val startSec = ((t / 1000f) - center / pxPerSec).coerceAtLeast(0f)
        val endSec = (t / 1000f) + center / pxPerSec
        var s = (kotlin.math.floor(startSec / stepSec) * stepSec)
        val paint = android.graphics.Paint().apply { color = 0xFF9A9AA2.toInt(); textSize = 10.sp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
        while (s <= endSec) {
            val x = center + (s - t / 1000f) * pxPerSec
            val major = (s / stepSec).roundToInt() % 2 == 1 || stepSec < 1f
            drawLine(Color(0xFF55555C), Offset(x, size.height - if (major) 7.dp.toPx() else 4.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
            if ((s / stepSec).roundToInt() % 2 == 1) {
                val label = if (stepSec < 1f) "%.2fs".format(s).trimEnd('0').trimEnd('.') + "" else "${s.roundToInt()}s"
                drawContext.canvas.nativeCanvas.drawText(label, x, size.height - 9.dp.toPx(), paint)
            }
            s += stepSec
        }
    }
}

@Composable
private fun Lane(h: Dp, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().height(h).clipToBounds(), content = content)
}

@Composable
private fun Item(
    vm: EditorViewModel,
    me: Selection,
    sel: Selection,
    startMs: Long,
    durationMs: Long,
    x: Float,
    pxPerMs: Float,
    viewW: Int,
    color: Color,
    label: String?,
    busy: Boolean = false,
    main: Boolean = false,
    badge: String? = null,
    content: @Composable BoxScope.(Float) -> Unit,
) {
    val w = durationMs * pxPerMs
    if (x + w < -50 || x > viewW + 50) return
    val density = LocalDensity.current
    val selected = me == sel
    val shape = RoundedCornerShape(6.dp)
    val hw = with(density) { HANDLE_W.toPx() }
    var dragAcc by remember { mutableFloatStateOf(0f) }
    var laneAcc by remember { mutableFloatStateOf(0f) }
    val laneH = with(density) { TRACK_H.toPx() }
    Box(
        Modifier
            .offset { IntOffset(x.roundToInt(), 0) }
            .width(with(density) { w.coerceAtLeast(2f).toDp() })
            .fillMaxHeight()
            .padding(vertical = 3.dp, horizontal = 0.5.dp),
    ) {
        Box(
            Modifier.fillMaxSize().clip(shape).background(color.copy(alpha = if (busy) 0.5f else 1f))
                .clickable { vm.selection = if (selected) Selection.None else me }
                .then(
                    if (selected && !main) Modifier.pointerInput(me) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragAcc = 0f; laneAcc = 0f },
                            onDragEnd = { vm.endLive() },
                            onDragCancel = { vm.endLive() },
                        ) { change, d ->
                            change.consume()
                            dragAcc += d.x
                            laneAcc += d.y
                            val laneDelta = when { laneAcc > laneH * 0.8f -> { laneAcc = 0f; -1 }; laneAcc < -laneH * 0.8f -> { laneAcc = 0f; 1 }; else -> 0 }
                            val newStart = startMs + (dragAcc / pxPerMs).toLong()
                            if (abs(d.x) > 0 || laneDelta != 0) {
                                dragAcc = 0f
                                vm.moveItem(me, newStart, laneDelta, liveOnly = true)
                            }
                        }
                    } else Modifier,
                ),
        ) {
            content(w)
            if (label != null) Text(
                label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = if (selected) HANDLE_W + 2.dp else 6.dp),
            )
            if (main) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(DkColors.Magenta))
            if (badge != null) Text(
                badge, color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = if (selected) HANDLE_W + 2.dp else 4.dp, top = 2.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
            )
        }
        if (selected) {
            Box(Modifier.fillMaxSize().border(2.dp, DkColors.Yellow, shape))
            // trim handles
            TrimHandle(Modifier.align(Alignment.CenterStart), true) { dx, end ->
                if (end) { vm.endLive(); return@TrimHandle }
                val dMs = (dx / pxPerMs).toLong()
                if (dMs == 0L) return@TrimHandle
                trim(vm, me, true, dMs)
            }
            TrimHandle(Modifier.align(Alignment.CenterEnd), false) { dx, end ->
                if (end) { vm.endLive(); return@TrimHandle }
                val dMs = (dx / pxPerMs).toLong()
                if (dMs == 0L) return@TrimHandle
                trim(vm, me, false, dMs)
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = hw
}

private fun trim(vm: EditorViewModel, me: Selection, left: Boolean, dMs: Long) {
    when (me) {
        is Selection.Clip -> {
            val c = vm.project.clips.firstOrNull { it.id == me.id } ?: return
            val dSrc = (dMs * c.speed).toLong()
            if (!c.reversed) {
                if (left) vm.trimClip(c.id, c.trimStartMs + dSrc, null) else vm.trimClip(c.id, null, c.trimEndMs + dSrc)
            } else {
                if (left) vm.trimClip(c.id, null, c.trimEndMs - dSrc) else vm.trimClip(c.id, c.trimStartMs - dSrc, null)
            }
        }
        else -> vm.trimItem(me, left, dMs, liveOnly = true)
    }
}

@Composable
private fun TrimHandle(modifier: Modifier, left: Boolean, onDrag: (Float, Boolean) -> Unit) {
    var acc by remember { mutableFloatStateOf(0f) }
    Box(
        modifier.width(HANDLE_W).fillMaxHeight()
            .clip(if (left) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
            .background(DkColors.Yellow)
            .pointerInput(left) {
                detectDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = { onDrag(0f, true) },
                    onDragCancel = { onDrag(0f, true) },
                ) { ch, d ->
                    ch.consume()
                    acc += d.x
                    onDrag(acc, false)
                    acc = 0f
                }
            },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.width(2.dp).height(16.dp).background(Color.Black.copy(alpha = 0.6f))) }
}

/** Filmstrip: only visible thumbnails are loaded. */
@Composable
private fun BoxScope.Strip(vm: EditorViewModel, uri: String, srcStartMs: Long, speed: Float, reversed: Boolean, w: Float, pxPerMs: Float, h: Dp, clip: VideoClip? = null) {
    val density = LocalDensity.current
    val hPx = with(density) { h.toPx() }
    val thumbW = hPx * 0.75f
    val n = (w / thumbW).toInt() + 1
    val thumbH = vm.profile.thumbHeightPx
    Row(Modifier.fillMaxSize()) {
        for (i in 0 until n.coerceAtMost(400)) {
            val rel = (i * thumbW / pxPerMs).toLong()
            val srcMs = clip?.sourceTimeAt(rel) ?: (srcStartMs + (rel * speed).toLong())
            Thumb(vm, uri, srcMs, thumbH, Modifier.width(with(density) { thumbW.toDp() }).fillMaxHeight())
        }
    }
    @Suppress("UNUSED_EXPRESSION") reversed
}

@Composable
private fun Thumb(vm: EditorViewModel, uri: String, ms: Long, h: Int, modifier: Modifier) {
    val q = (ms / 500) * 500
    val img by produceState<ImageBitmap?>(vm.thumbs.cached(uri, q, h)?.asImageBitmap(), uri, q) {
        value = vm.thumbs.get(uri, q, h)?.asImageBitmap()
    }
    val b = img
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop) else Box(modifier.background(Color(0xFF26262B)))
}

@Composable
private fun BoxScope.Waveform(peaks: FloatArray?, a: AudioClip, w: Float, pxPerMs: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val hh = size.height
        if (peaks != null && peaks.isNotEmpty()) {
            val step = 3f
            var x = 0f
            while (x < size.width) {
                val rel = x / pxPerMs
                val src = a.trimStartMs + rel * a.speed
                val idx = (src / 20f).toInt().coerceIn(0, peaks.lastIndex)
                var g = 1f
                if (a.gainKeys.isNotEmpty()) g = gainAt(a.gainKeys, rel.toLong())
                val v = peaks[idx] * a.volume.coerceAtMost(2f) * g
                val ph = (v * hh * 0.42f).coerceAtLeast(1f)
                drawLine(Color(0xCCFFFFFF), Offset(x, hh / 2 - ph), Offset(x, hh / 2 + ph), 1.5f)
                x += step
            }
        }
        // ducking automation line
        if (a.gainKeys.isNotEmpty()) {
            val path = Path()
            a.gainKeys.forEachIndexed { i, k ->
                val px = k.timeMs * pxPerMs
                val py = hh * (1f - k.gain) * 0.8f + hh * 0.1f
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, DkColors.Yellow, style = Stroke(width = 2f))
        }
        // beat marks
        a.beats.forEach { b ->
            val rel = (b - a.trimStartMs) / a.speed
            if (rel >= 0) drawCircle(DkColors.Yellow, 3.dp.toPx(), Offset(rel * pxPerMs, hh - 5.dp.toPx()))
        }
    }
    if (peaks == null) Icon(Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(14.dp))
}
